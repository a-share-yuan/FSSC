package com.fssc.invoice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.invoice.entity.InvHandover;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/** 发票域：InvHandover（带 tenant_id） */
@Mapper
public interface InvHandoverMapper extends BaseMapper<InvHandover> {

    /**
     * 交接汇总：按期间（制单月份）×移交部门统计单数/清单行数/份数。
     * 口径＝审批通过及已接收的交接单（APPROVED/RECEIVED）；份数＝Σ明细 copies，行数＝明细行数。
     * 原生 SQL 两侧显式带 tenant_id：租户拦截器只改主表，不改 @Select 片段（同 selectUsedCountDiff 规则）。
     */
    @Select("<script>"
            + "SELECT DATE_FORMAT(h.handover_date, '%Y-%m') AS period, h.from_dept_id AS deptId, "
            + "COUNT(DISTINCT h.id) AS handoverCount, COUNT(l.id) AS lineCount, "
            + "COALESCE(SUM(l.copies), 0) AS copies "
            + "FROM inv_handover h "
            + "JOIN inv_handover_line l ON l.handover_id = h.id AND l.tenant_id = #{tenantId} AND l.del_flag = 0 "
            + "WHERE h.tenant_id = #{tenantId} AND h.del_flag = 0 AND h.status IN ('APPROVED','RECEIVED') "
            + "<if test='from != null and from != \"\"'> AND h.handover_date &gt;= #{from} </if>"
            + "<if test='to != null and to != \"\"'> AND h.handover_date &lt;= #{to} </if>"
            + "<if test='deptId != null'> AND h.from_dept_id = #{deptId} </if>"
            + "<if test='companyId != null'> AND h.company_id = #{companyId} </if>"
            + "GROUP BY DATE_FORMAT(h.handover_date, '%Y-%m'), h.from_dept_id "
            + "ORDER BY period DESC, deptId"
            + "</script>")
    List<Map<String, Object>> selectSummary(@Param("tenantId") Long tenantId,
                                            @Param("from") String from,
                                            @Param("to") String to,
                                            @Param("deptId") Long deptId,
                                            @Param("companyId") Long companyId);
}