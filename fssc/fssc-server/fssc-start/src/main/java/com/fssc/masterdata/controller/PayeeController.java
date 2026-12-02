package com.fssc.masterdata.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.common.util.AssertUtil;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.masterdata.entity.MdPayee;
import com.fssc.masterdata.service.PayeeService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 主数据 Payee（/api/tenant/masterdata/payee/**） */
@RestController
@RequestMapping("/api/tenant/masterdata/payee")
@RequiredArgsConstructor
public class PayeeController {

    private final PayeeService service;

    // 只读查询放开给所有登录租户用户：单据发起页表单必用（写操作仍需权限）
    @GetMapping("/page")
    public Result<PageResult<MdPayee>> page(PageQuery query, String keyword) {
        return Result.success(service.page(query.getPageNum(), query.getPageSize(), keyword));
    }

    @RequiresPerm("md:payee:create")
    @OperLog(module = "PAYEE", operType = "INSERT", desc = "新增Payee")
    @PostMapping("/create")
    public Result<Long> create(@RequestBody MdPayee e) {
        return Result.success(service.create(e));
    }

    @RequiresPerm("md:payee:update")
    @OperLog(module = "PAYEE", operType = "UPDATE", desc = "更新Payee")
    @PostMapping("/update")
    public Result<Void> update(@RequestBody MdPayee e) {
        service.update(e);
        return Result.success();
    }

    @RequiresPerm("md:payee:update")
    @OperLog(module = "PAYEE", operType = "UPDATE", desc = "Payee启用/停用")
    @PostMapping("/{id}/enable")
    public Result<Void> enable(@PathVariable Long id, @RequestParam boolean enable) {
        service.enable(id, enable);
        return Result.success();
    }

    @RequiresPerm("md:payee:delete")
    @OperLog(module = "PAYEE", operType = "DELETE", desc = "删除收款方")
    @PostMapping("/{id}/delete")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    // ------------------------------------------------------------------
    // 个人中心收款信息自助：本人视角免权限码（与站内信 /system/message/page、
    // 抄送 /wf/query/cc/mine 同型——个人数据不该要求主数据管理权限）。
    // 写路径的归属由服务端强制（EMPLOYEE + refId=登录人），主键可枚举也不给越权面；
    // 变更经 @OperLog 落操作日志，账号/开户行变化另走 PayeeService 既有审计轨迹。
    // ------------------------------------------------------------------

    /** 本人名下收款账户清单（只读） */
    @GetMapping("/mine")
    public Result<List<MdPayee>> mine() {
        LoginUser me = requireTenantUser();
        return Result.success(service.mine(me.getUserId()));
    }

    @OperLog(module = "PAYEE", operType = "INSERT", desc = "自助新增本人收款账户")
    @PostMapping("/mine/create")
    public Result<Long> mineCreate(@RequestBody MdPayee e) {
        LoginUser me = requireTenantUser();
        return Result.success(service.createMine(e, me.getUserId(), me.getRealName()));
    }

    @OperLog(module = "PAYEE", operType = "UPDATE", desc = "自助修改本人收款账户")
    @PostMapping("/mine/update")
    public Result<Void> mineUpdate(@RequestBody MdPayee e) {
        LoginUser me = requireTenantUser();
        service.updateMine(e, me.getUserId());
        return Result.success();
    }

    /** 平台端账号无租户上下文（md_payee 按租户隔离），不开放收款自助 */
    private LoginUser requireTenantUser() {
        LoginUser me = UserContext.getRequired();
        AssertUtil.isTrue(me.isTenant(), ErrorCode.PERMISSION_DENIED, "平台账号不支持收款信息自助维护");
        return me;
    }
}
