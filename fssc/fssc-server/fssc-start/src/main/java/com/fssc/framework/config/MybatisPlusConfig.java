package com.fssc.framework.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.fssc.framework.tenant.FsscTenantLineHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置。最关键的是【拦截器注册顺序】：
 * <pre>
 *   interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(handler)); // ① 租户：必须先
 *   interceptor.addInnerInterceptor(new PaginationInnerInterceptor(MYSQL)); // ② 分页：必须后
 * </pre>
 * 顺序反了会导致分页 count 语句不带 tenant_id —— 列表只有本租户数据，总数却是全库的，
 * 总数本身就已经泄露了其他租户的数据规模（高危坑，已在架构文档 2.2 标注）。
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 目标集团切换 既有系统 时：① 设 {@code fssc.db.type=oracle}（环境变量 FSSC_DB_TYPE 可覆盖）；
     * 注意：PaginationInnerInterceptor 只负责 MyBatis-Plus 分页，代码中约 101 处
     * {@code .last("LIMIT ...")} 为原样拼接，切库后仍需逐条改 FETCH/OFFSET。
     */
    @Value("${fssc.db.type:mysql}")
    private String dbType;

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor(FsscTenantLineHandler tenantLineHandler) {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // ① 多租户：所有业务表 SQL 自动追加 tenant_id 过滤（数据防线）
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(tenantLineHandler));
        // ② 分页：必须在租户拦截器之后，否则 count 不带 tenant_id
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(resolveDbType(dbType)));
        return interceptor;
    }

    /** 方言解析：未知值一律回落 MYSQL（fail-safe，避免配置笔误导致全站分页崩） */
    public static DbType resolveDbType(String type) {
        if (type == null || type.isBlank()) {
            return DbType.MYSQL;
        }
        return switch (type.trim().toLowerCase()) {
            case "oracle" -> DbType.ORACLE;
            case "postgresql", "pgsql" -> DbType.POSTGRE_SQL;
            case "mysql" -> DbType.MYSQL;
            default -> DbType.MYSQL;
        };
    }
}
