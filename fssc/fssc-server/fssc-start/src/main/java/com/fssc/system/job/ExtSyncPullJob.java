package com.fssc.system.job;

import com.fssc.framework.job.JobHeartbeatService;
import com.fssc.system.service.ExtSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 组织/人员同步定时拉取（备用通道）。
 *
 * <p>每日 02:30 执行，逐租户读取 {@code ext_interface_config(category=EXT_SYNC, status=ENABLED)}
 * 的拉取地址；没有启用配置的租户完全不外呼、不写日志——<b>默认关闭</b>，
 * 客户在「外部接口配置 → 组织人员同步」里启用并填地址后才开始拉取。</p>
 *
 * <p>与推送通道共用 {@code ExtSyncService#pushBatch} 的 upsert 与映射表，幂等键相同，
 * 因此推送与拉取同时开启也不会产生重复组织/用户。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExtSyncPullJob {

    private final ExtSyncService extSyncService;
    private final JobHeartbeatService jobHeartbeatService;

    @Scheduled(cron = "0 30 2 * * ?")
    public void pull() {
        jobHeartbeatService.run("ExtSyncPullJob", () -> {
            int done = extSyncService.pullAllEnabledTenants();
            if (done == 0) {
                log.debug("[外部同步] 无启用的拉取通道，跳过本轮");
            } else {
                log.info("[外部同步] 本轮完成 {} 个租户的组织人员拉取", done);
            }
        });
    }
}
