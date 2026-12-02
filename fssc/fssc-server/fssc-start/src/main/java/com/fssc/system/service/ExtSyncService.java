package com.fssc.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.system.dto.ExtSyncDto;
import com.fssc.system.entity.ExtInterfaceConfig;
import com.fssc.system.entity.IntegrationCallLog;
import com.fssc.system.entity.SysCompany;
import com.fssc.system.entity.SysDept;
import com.fssc.system.entity.SysExtOrgMap;
import com.fssc.system.entity.SysPost;
import com.fssc.system.entity.SysUser;
import com.fssc.system.mapper.ExtInterfaceConfigMapper;
import com.fssc.system.mapper.IntegrationCallLogMapper;
import com.fssc.system.mapper.SysCompanyMapper;
import com.fssc.system.mapper.SysDeptMapper;
import com.fssc.system.mapper.SysExtOrgMapMapper;
import com.fssc.system.mapper.SysPostMapper;
import com.fssc.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 组织/人员外部同步（推送为主 + 定时拉取备用，默认关闭）。
 *
 * <p>通道形态：外部系统（HR/OA）按外部编码把公司/部门/岗位/用户推给
 * {@code POST /api/open/ext-sync/push}；也可由本服务的拉取适配器按
 * {@code ext_interface_config(category=EXT_SYNC)} 上配置的 URL 定时拉取。两条腿共用
 * {@link #pushBatch} 的同一套 upsert 与映射表——<b>幂等键＝tenant_id + 类型 + 外部编码</b>，
 * 重复推送只更新，不产生第二条组织/用户。</p>
 *
 * <p>开关：{@code ext_interface_config} 中 category=EXT_SYNC 且 status=ENABLED 才生效；
 * 未配置或停用时推送返回 401/400 且不落业务表（默认关闭，按客户启用）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExtSyncService {

    public static final String CATEGORY = "EXT_SYNC";
    private static final Set<String> TYPES = Set.of("ORG", "DEPT", "POST", "USER");
    private static final int LOG_BODY_LIMIT = 4000;

    private final SysExtOrgMapMapper mapMapper;
    private final SysCompanyMapper companyMapper;
    private final SysDeptMapper deptMapper;
    private final SysPostMapper postMapper;
    private final SysUserMapper userMapper;
    private final ExtInterfaceConfigMapper configMapper;
    private final IntegrationCallLogMapper callLogMapper;
    private final PasswordEncoder passwordEncoder;

    private final ObjectMapper om = new ObjectMapper();

    // ------------------------------------------------------------------
    // 入站推送（开放端点）
    // ------------------------------------------------------------------

    /**
     * 按令牌解析租户并执行推送。令牌即 ext_interface_config.api_key；
     * 未配置/停用/令牌不匹配一律拒绝（fail-closed），不落业务表。
     */
    public Map<String, Object> pushByToken(String token, String rawBody, String remoteAddr) {
        if (token == null || token.isBlank()) {
            throw new BizException(ErrorCode.FORBIDDEN, "缺少 X-Ext-Sync-Token 请求头");
        }
        ExtInterfaceConfig[] holder = new ExtInterfaceConfig[1];
        TenantContext.runIgnoreTenant(() -> holder[0] = configMapper.selectOne(
                new LambdaQueryWrapper<ExtInterfaceConfig>()
                        .eq(ExtInterfaceConfig::getCategory, CATEGORY)
                        .eq(ExtInterfaceConfig::getApiKey, token.trim())
                        .eq(ExtInterfaceConfig::getStatus, "ENABLED")
                        .last("LIMIT 1")));
        ExtInterfaceConfig cfg = holder[0];
        if (cfg == null) {
            log.warn("[外部同步] 拒绝推送：令牌未匹配到启用的 EXT_SYNC 配置 ip={}", remoteAddr);
            throw new BizException(ErrorCode.FORBIDDEN, "同步通道未启用或令牌无效");
        }
        Long tenantId = cfg.getTenantId();
        final Map<String, Object>[] result = new Map[1];
        final BizException[] err = new BizException[1];
        TenantContext.callAs(tenantId, () -> {
            try {
                result[0] = pushBatch(parseBody(rawBody), "API", "inbound://ext-sync/push", rawBody);
            } catch (BizException e) {
                // 异常跨 TenantContext.callAs 边界搬运到调用线程重抛（下方 throw err[0]），
                // 不在此处吞掉：保证令牌/幂等校验失败原样冒泡给外部推送方
                err[0] = e;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
        return result[0];
    }

    /** 批量 upsert（推送与拉取共用）。返回每条结果与成功/失败计数。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pushBatch(List<ExtSyncDto> items, String source, String requestUrl, String rawBody) {
        long start = System.currentTimeMillis();
        if (items == null || items.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "同步数据为空");
        }
        List<Map<String, Object>> results = new ArrayList<>();
        int ok = 0;
        int fail = 0;
        for (ExtSyncDto dto : items) {
            try {
                Map<String, Object> r = pushOne(dto, source);
                results.add(r);
                ok++;
            } catch (Exception e) {
                fail++;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("type", dto == null ? null : dto.getType());
                r.put("code", dto == null ? null : dto.getCode());
                r.put("success", false);
                r.put("message", e.getMessage());
                results.add(r);
                log.warn("[外部同步] {} {} 同步失败: {}", dto == null ? null : dto.getType(),
                        dto == null ? null : dto.getCode(), e.getMessage());
            }
        }
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("total", items.size());
        ret.put("success", ok);
        ret.put("fail", fail);
        ret.put("results", results);
        writeLog(requestUrl, rawBody, ret, fail == 0, System.currentTimeMillis() - start,
                fail == 0 ? null : fail + " 条失败");
        return ret;
    }

    /** 单条 upsert：类型分流；映射表为幂等键。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pushOne(ExtSyncDto dto, String source) {
        if (dto == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "同步行为空");
        }
        String type = dto.getType() == null ? "" : dto.getType().trim().toUpperCase();
        if (!TYPES.contains(type)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "type 只支持 ORG/DEPT/POST/USER，实际: " + dto.getType());
        }
        if (dto.getCode() == null || dto.getCode().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "code（外部编码）必填");
        }
        String code = dto.getCode().trim();
        String name = dto.getName() == null || dto.getName().isBlank() ? code : dto.getName().trim();
        boolean created;
        Long internalId;
        switch (type) {
            case "ORG" -> {
                created = upsertCompany(dto, code, name);
                internalId = internalIdOf(type, code);
            }
            case "DEPT" -> {
                created = upsertDept(dto, code, name);
                internalId = internalIdOf(type, code);
            }
            case "POST" -> {
                created = upsertPost(dto, code, name);
                internalId = internalIdOf(type, code);
            }
            default -> {
                created = upsertUser(dto, code, name);
                internalId = internalIdOf(type, code);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("type", type);
        r.put("code", code);
        r.put("internalId", internalId);
        r.put("action", created ? "CREATED" : "UPDATED");
        r.put("success", true);
        return r;
    }

    // ------------------------------------------------------------------
    // 拉取适配器
    // ------------------------------------------------------------------

    /** 当前租户手动拉取（无启用配置时明确报错，不静默成功） */
    public Map<String, Object> pullNow() {
        ExtInterfaceConfig cfg = currentConfig();
        if (cfg == null) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "未配置启用的组织人员同步通道（外部接口配置 → 组织人员同步），请先启用并填写拉取地址");
        }
        return pull(cfg);
    }

    /** 按配置拉取：GET apiUrl，响应支持数组或 {data:[...]} 两种形态 */
    public Map<String, Object> pull(ExtInterfaceConfig cfg) {
        String url = cfg.getApiUrl();
        if (url == null || url.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "同步通道未填写拉取地址（apiUrl）");
        }
        long start = System.currentTimeMillis();
        String body = null;
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url.trim()))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json")
                    .GET();
            if (cfg.getApiKey() != null && !cfg.getApiKey().isBlank()) {
                rb.header("X-Ext-Sync-Token", cfg.getApiKey().trim());
            }
            HttpResponse<String> resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            body = resp.body();
            if (resp.statusCode() / 100 != 2) {
                writeLog(url, null, body, false, System.currentTimeMillis() - start,
                        "拉取源返回 HTTP " + resp.statusCode());
                throw new BizException(ErrorCode.PARAM_INVALID, "拉取源返回 HTTP " + resp.statusCode());
            }
            List<ExtSyncDto> items = parsePullBody(body);
            Map<String, Object> r = pushBatch(items, "PULL", url, body);
            r.put("source", url);
            return r;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            writeLog(url, null, body, false, System.currentTimeMillis() - start, e.getMessage());
            throw new BizException(ErrorCode.PARAM_INVALID, "拉取失败: " + e.getMessage());
        }
    }

    /** 每日拉取（默认关闭：无启用配置时不外呼、不写日志） */
    public int pullAllEnabledTenants() {
        List<ExtInterfaceConfig> configs = new ArrayList<>();
        TenantContext.runIgnoreTenant(() -> configs.addAll(configMapper.selectList(
                new LambdaQueryWrapper<ExtInterfaceConfig>()
                        .eq(ExtInterfaceConfig::getCategory, CATEGORY)
                        .eq(ExtInterfaceConfig::getStatus, "ENABLED"))));
        int done = 0;
        for (ExtInterfaceConfig cfg : configs) {
            String url = cfg.getApiUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            final Map<String, Object>[] r = new Map[1];
            final Exception[] err = new Exception[1];
            TenantContext.callAs(cfg.getTenantId(), () -> {
                try {
                    r[0] = pull(cfg);
                } catch (Exception e) {
                    // 异常跨 TenantContext.callAs 边界搬运到调用线程，由下方统一 log.warn 记录，
                    // 拉取失败不中断其余租户的调度
                    err[0] = e;
                }
            });
            if (err[0] != null) {
                log.warn("[外部同步] 租户 {} 拉取失败: {}", cfg.getTenantId(), err[0].getMessage());
            } else {
                log.info("[外部同步] 租户 {} 拉取完成: {}", cfg.getTenantId(), r[0]);
                done++;
            }
        }
        return done;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public PageResult<SysExtOrgMap> mappingPage(long pageNum, long pageSize, String extType, String keyword) {
        LambdaQueryWrapper<SysExtOrgMap> qw = new LambdaQueryWrapper<>();
        if (extType != null && !extType.isBlank()) {
            qw.eq(SysExtOrgMap::getExtType, extType.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(SysExtOrgMap::getExtCode, keyword)
                    .or().like(SysExtOrgMap::getExtName, keyword));
        }
        qw.orderByDesc(SysExtOrgMap::getId);
        Page<SysExtOrgMap> p = mapMapper.selectPage(Page.of(pageNum, pageSize), qw);
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    /** 通道状态：是否启用、拉取地址、令牌是否已配（不回显令牌原文）、映射条数 */
    public Map<String, Object> status() {
        ExtInterfaceConfig cfg = currentConfig();
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("enabled", cfg != null);
        ret.put("category", CATEGORY);
        if (cfg != null) {
            ret.put("interfaceCode", cfg.getInterfaceCode());
            ret.put("apiUrl", cfg.getApiUrl());
            ret.put("tokenConfigured", cfg.getApiKey() != null && !cfg.getApiKey().isBlank());
            ret.put("remark", cfg.getRemark());
        }
        ret.put("mappingCount", mapMapper.selectCount(null));
        return ret;
    }

    public ExtInterfaceConfig currentConfig() {
        return configMapper.selectOne(new LambdaQueryWrapper<ExtInterfaceConfig>()
                .eq(ExtInterfaceConfig::getCategory, CATEGORY)
                .eq(ExtInterfaceConfig::getStatus, "ENABLED")
                .last("LIMIT 1"));
    }

    // ------------------------------------------------------------------
    // upsert 实现
    // ------------------------------------------------------------------

    private boolean upsertCompany(ExtSyncDto dto, String code, String name) {
        SysExtOrgMap map = findMap("ORG", code);
        SysCompany c = map == null ? null : companyMapper.selectById(map.getInternalId());
        if (c == null) {
            c = companyMapper.selectOne(new LambdaQueryWrapper<SysCompany>()
                    .eq(SysCompany::getCompanyCode, code).last("LIMIT 1"));
        }
        Long parentId = 0L;
        String ancestors = "0";
        if (dto.getParentCode() != null && !dto.getParentCode().isBlank()) {
            SysExtOrgMap pm = findMap("ORG", dto.getParentCode().trim());
            SysCompany parent = pm == null ? null : companyMapper.selectById(pm.getInternalId());
            if (parent == null) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "上级公司编码 " + dto.getParentCode() + " 尚未同步，请先推送上级组织");
            }
            parentId = parent.getId();
            ancestors = (parent.getAncestors() == null ? "0" : parent.getAncestors()) + "," + parentId;
        }
        boolean created = c == null;
        if (created) {
            c = new SysCompany();
            c.setCompanyCode(code);
            c.setCompanyName(name);
            c.setParentId(parentId);
            c.setAncestors(ancestors);
            c.setSort(99);
            c.setStatus(statusOf(dto));
            c.setArchiveMode("CENTRAL");
            companyMapper.insert(c);
        } else {
            SysCompany upd = new SysCompany();
            upd.setId(c.getId());
            upd.setCompanyName(name);
            upd.setParentId(parentId);
            upd.setAncestors(ancestors);
            upd.setStatus(statusOf(dto));
            companyMapper.updateById(upd);
        }
        saveMap("ORG", code, name, c.getId(), dto.getStatus());
        return created;
    }

    private boolean upsertDept(ExtSyncDto dto, String code, String name) {
        SysExtOrgMap map = findMap("DEPT", code);
        SysDept d = map == null ? null : deptMapper.selectById(map.getInternalId());
        if (d == null) {
            d = deptMapper.selectOne(new LambdaQueryWrapper<SysDept>()
                    .eq(SysDept::getDeptCode, code).last("LIMIT 1"));
        }
        Long companyId = resolveCompanyId(dto.getCompanyCode());
        if (companyId == null && d != null) {
            companyId = d.getCompanyId();
        }
        if (companyId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "部门 " + code + " 缺少所属公司（companyCode 未同步或未提供）");
        }
        Long parentId = 0L;
        String ancestors = "0";
        if (dto.getParentCode() != null && !dto.getParentCode().isBlank()) {
            SysExtOrgMap pm = findMap("DEPT", dto.getParentCode().trim());
            SysDept parent = pm == null ? null : deptMapper.selectById(pm.getInternalId());
            if (parent == null) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "上级部门编码 " + dto.getParentCode() + " 尚未同步，请先推送上级部门");
            }
            parentId = parent.getId();
            ancestors = (parent.getAncestors() == null ? "0" : parent.getAncestors()) + "," + parentId;
        }
        boolean created = d == null;
        if (created) {
            d = new SysDept();
            d.setCompanyId(companyId);
            d.setDeptCode(code);
            d.setDeptName(name);
            d.setParentId(parentId);
            d.setAncestors(ancestors);
            d.setSort(99);
            d.setStatus(statusOf(dto));
            deptMapper.insert(d);
        } else {
            SysDept upd = new SysDept();
            upd.setId(d.getId());
            upd.setCompanyId(companyId);
            upd.setDeptName(name);
            upd.setParentId(parentId);
            upd.setAncestors(ancestors);
            upd.setStatus(statusOf(dto));
            deptMapper.updateById(upd);
        }
        saveMap("DEPT", code, name, d.getId(), dto.getStatus());
        return created;
    }

    private boolean upsertPost(ExtSyncDto dto, String code, String name) {
        SysExtOrgMap map = findMap("POST", code);
        SysPost p = map == null ? null : postMapper.selectById(map.getInternalId());
        if (p == null) {
            p = postMapper.selectOne(new LambdaQueryWrapper<SysPost>()
                    .eq(SysPost::getPostCode, code).last("LIMIT 1"));
        }
        Long companyId = resolveCompanyId(dto.getCompanyCode());
        Long deptId = resolveDeptId(dto.getDeptCode());
        if (companyId == null && p != null) {
            companyId = p.getCompanyId();
        }
        if (deptId == null && p != null) {
            deptId = p.getDeptId();
        }
        if (deptId != null && companyId == null) {
            SysDept d = deptMapper.selectById(deptId);
            companyId = d == null ? null : d.getCompanyId();
        }
        boolean created = p == null;
        if (created) {
            p = new SysPost();
            p.setCompanyId(companyId);
            p.setDeptId(deptId);
            p.setPostCode(code);
            p.setPostName(name);
            p.setSort(99);
            p.setStatus(statusOf(dto));
            postMapper.insert(p);
        } else {
            SysPost upd = new SysPost();
            upd.setId(p.getId());
            upd.setCompanyId(companyId);
            upd.setDeptId(deptId);
            upd.setPostName(name);
            upd.setStatus(statusOf(dto));
            postMapper.updateById(upd);
        }
        saveMap("POST", code, name, p.getId(), dto.getStatus());
        return created;
    }

    private boolean upsertUser(ExtSyncDto dto, String code, String name) {
        String loginName = dto.getLoginName() == null || dto.getLoginName().isBlank()
                ? code : dto.getLoginName().trim();
        SysExtOrgMap map = findMap("USER", code);
        SysUser u = map == null ? null : userMapper.selectById(map.getInternalId());
        if (u == null) {
            u = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getUserName, loginName).last("LIMIT 1"));
        }
        Long companyId = resolveCompanyId(dto.getCompanyCode());
        Long deptId = resolveDeptId(dto.getDeptCode());
        Long postId = resolvePostId(dto.getPostCode());
        if (companyId == null && u != null) {
            companyId = u.getCompanyId();
        }
        if (deptId == null && u != null) {
            deptId = u.getDeptId();
        }
        if (postId == null && u != null) {
            postId = u.getPostId();
        }
        boolean created = u == null;
        if (created) {
            u = new SysUser();
            u.setUserName(loginName);
            u.setNickName(name);
            u.setEmpNo(dto.getEmpNo());
            // 同步建号不给可猜口令：置随机值，登录须走 SSO 或由管理员重置口令
            u.setPassword(passwordEncoder.encode("SYNC-" + UUID.randomUUID()));
            u.setCompanyId(companyId);
            u.setDeptId(deptId);
            u.setPostId(postId);
            u.setPhone(dto.getMobile());
            u.setEmail(dto.getEmail());
            u.setStatus(statusOf(dto));
            u.setIsAdmin(0);
            userMapper.insert(u);
            log.warn("[外部同步] 新建用户 {}（{}）口令为随机值，须由管理员重置或走单点登录", loginName, code);
        } else {
            SysUser upd = new SysUser();
            upd.setId(u.getId());
            upd.setNickName(name);
            upd.setEmpNo(dto.getEmpNo());
            upd.setCompanyId(companyId);
            upd.setDeptId(deptId);
            upd.setPostId(postId);
            upd.setPhone(dto.getMobile());
            upd.setEmail(dto.getEmail());
            upd.setStatus(statusOf(dto));
            userMapper.updateById(upd);
        }
        saveMap("USER", code, name, u.getId(), dto.getStatus());
        return created;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private SysExtOrgMap findMap(String type, String code) {
        return mapMapper.selectOne(new LambdaQueryWrapper<SysExtOrgMap>()
                .eq(SysExtOrgMap::getExtType, type)
                .eq(SysExtOrgMap::getExtCode, code)
                .last("LIMIT 1"));
    }

    private Long internalIdOf(String type, String code) {
        SysExtOrgMap m = findMap(type, code);
        return m == null ? null : m.getInternalId();
    }

    private void saveMap(String type, String code, String name, Long internalId, String extStatus) {
        SysExtOrgMap map = findMap(type, code);
        String status = extStatus != null && "DISABLED".equalsIgnoreCase(extStatus.trim()) ? "DISABLED" : "NORMAL";
        if (map == null) {
            map = new SysExtOrgMap();
            map.setExtType(type);
            map.setExtCode(code);
            map.setExtName(name);
            map.setInternalId(internalId);
            map.setSource("SYNC");
            map.setSyncTime(LocalDateTime.now());
            map.setStatus(status);
            mapMapper.insert(map);
        } else {
            SysExtOrgMap upd = new SysExtOrgMap();
            upd.setId(map.getId());
            upd.setExtName(name);
            upd.setInternalId(internalId);
            upd.setSyncTime(LocalDateTime.now());
            upd.setStatus(status);
            mapMapper.updateById(upd);
        }
    }

    private Long resolveCompanyId(String companyCode) {
        if (companyCode == null || companyCode.isBlank()) {
            return null;
        }
        SysExtOrgMap m = findMap("ORG", companyCode.trim());
        if (m != null) {
            return m.getInternalId();
        }
        SysCompany c = companyMapper.selectOne(new LambdaQueryWrapper<SysCompany>()
                .eq(SysCompany::getCompanyCode, companyCode.trim()).last("LIMIT 1"));
        return c == null ? null : c.getId();
    }

    private Long resolveDeptId(String deptCode) {
        if (deptCode == null || deptCode.isBlank()) {
            return null;
        }
        SysExtOrgMap m = findMap("DEPT", deptCode.trim());
        if (m != null) {
            return m.getInternalId();
        }
        SysDept d = deptMapper.selectOne(new LambdaQueryWrapper<SysDept>()
                .eq(SysDept::getDeptCode, deptCode.trim()).last("LIMIT 1"));
        return d == null ? null : d.getId();
    }

    private Long resolvePostId(String postCode) {
        if (postCode == null || postCode.isBlank()) {
            return null;
        }
        SysExtOrgMap m = findMap("POST", postCode.trim());
        if (m != null) {
            return m.getInternalId();
        }
        SysPost p = postMapper.selectOne(new LambdaQueryWrapper<SysPost>()
                .eq(SysPost::getPostCode, postCode.trim()).last("LIMIT 1"));
        return p == null ? null : p.getId();
    }

    private static String statusOf(ExtSyncDto dto) {
        String s = dto.getStatus();
        return s != null && "DISABLED".equalsIgnoreCase(s.trim()) ? "DISABLED" : "NORMAL";
    }

    /** 解析推送体：支持单对象、数组、{data:[...]} 三种形态 */
    private List<ExtSyncDto> parseBody(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体为空");
        }
        try {
            return toItems(om.readTree(rawBody));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不是合法 JSON: " + e.getMessage());
        }
    }

    /** 拉取体：数组或 {data:[...]}（兼容常见分页包装） */
    private List<ExtSyncDto> parsePullBody(String body) {
        if (body == null || body.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "拉取源返回空响应");
        }
        try {
            return toItems(om.readTree(body));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "拉取源响应不是合法 JSON: " + e.getMessage());
        }
    }

    private List<ExtSyncDto> toItems(JsonNode root) throws Exception {
        JsonNode arr = root;
        if (root != null && root.isObject() && root.has("data")) {
            arr = root.get("data");
        }
        if (arr == null || !arr.isArray()) {
            // 单对象也允许
            if (root != null && root.isObject()) {
                return List.of(om.treeToValue(root, ExtSyncDto.class));
            }
            throw new BizException(ErrorCode.PARAM_INVALID, "同步数据须为数组或 {\"data\":[...]}");
        }
        List<ExtSyncDto> list = new ArrayList<>();
        for (JsonNode n : arr) {
            list.add(om.treeToValue(n, ExtSyncDto.class));
        }
        return list;
    }

    private void writeLog(String url, String requestBody, Object response, boolean success, long durationMs,
                          String errorMsg) {
        try {
            IntegrationCallLog logRow = new IntegrationCallLog();
            logRow.setCategory(CATEGORY);
            logRow.setInterfaceCode("EXT_SYNC");
            logRow.setMethod(requestBody == null ? "GET" : "POST");
            logRow.setRequestUrl(url == null ? "inbound://ext-sync" : truncate(url, 500));
            logRow.setRequestBody(truncate(requestBody, LOG_BODY_LIMIT));
            logRow.setResponseBody(truncate(response == null ? null : om.writeValueAsString(response), LOG_BODY_LIMIT));
            logRow.setStatusCode(success ? 200 : 500);
            logRow.setSuccess(success ? 1 : 0);
            logRow.setDurationMs((int) Math.min(durationMs, Integer.MAX_VALUE));
            logRow.setErrorMsg(truncate(errorMsg, 1000));
            callLogMapper.insert(logRow);
        } catch (Exception e) {
            log.warn("[外部同步] 写集成调用日志失败（不影响同步结果）: {}", e.getMessage());
        }
    }

    private static String truncate(String s, int limit) {
        if (s == null) {
            return null;
        }
        return s.length() <= limit ? s : s.substring(0, limit);
    }
}
