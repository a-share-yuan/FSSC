package com.fssc.masterdata.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 表单配置发布版本快照（OPT-18）。
 *
 * <p>md_form_config 无草稿态，保存即生效（status=NORMAL），故每次经
 * {@code FormConfigService.publish} 的保存都落一版快照；历史只追加不删除，
 * 回滚＝取旧版 config_json 走同一发布点重新发布（会再产生一版新快照）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("md_form_config_version")
public class MdFormConfigVersion extends TenantAuditBase {

    private static final long serialVersionUID = 1L;

    /** 表单配置ID md_form_config.id */
    private Long configId;

    /** 版本号（同一配置内自增，从 1 起） */
    private Integer version;

    /** 发布时的配置JSON快照 */
    private String configJson;

    /** 发布时间 */
    private LocalDateTime publishTime;

    /** 发布人用户名 */
    private String operator;
}