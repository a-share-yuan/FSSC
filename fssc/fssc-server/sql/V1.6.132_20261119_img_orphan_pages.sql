-- V1.6.132 2026-11-19  清理影像页「引用断裂」历史行（P2-14）
--
-- 现象：G8.5 OCR 报「参数校验失败：文件不存在: 4 / 5」。
-- 定位：fssc_image.img_file 里 id=2/3 两行的 file_id=4/5，而 fssc.sys_file 里没有 id=4/5
--       （清库时先删了 sys_file 行，没同步删 img_file 页行）→ 页面永远取不到流，OCR 必失败。
--       实证：tools/image_orphan_scan.py 报 B 类 2 行，与报错文案里的 4 / 5 完全对应。
--
-- 处置：逻辑删除这两条页行（保留审计，不物理删），批次 2/3 变为空批次，由业务决定是否一并清理。
--       不做「补挂文件」——原文件内容已不可考，补一个别的文件进去等于伪造影像。
--
-- 幂等：按 id + file_id 双重定位，重复执行影响 0 行。
-- 回滚：把 del_flag 改回 0 即可（见文件末尾注释），但回滚后 OCR 仍会失败，不建议。
--
-- [注意]  跨库脚本：本文件必须在 fssc_image 库执行（USE 已写死，且只在库存在时生效）。

USE fssc_image;

UPDATE img_file
   SET del_flag = 1,
       remark   = CONCAT(LEFT(COALESCE(remark, ''), 400),
                          ' | 2026-11-19 P2-14：file_id 在 sys_file 中不存在（引用断裂），逻辑删除')
 WHERE id IN (2, 3)
   AND file_id IN (4, 5)
   AND del_flag = 0;

-- 回滚：
-- UPDATE img_file SET del_flag = 0 WHERE id IN (2, 3);
