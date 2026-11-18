package cc.miaooo.waves.task.enum

/**
 * 导入行级状态（前端「预检查状态 / 导入状态」列的数据来源）。
 */
enum class RowStatus {
    /** 待检查：parse 完成，尚未进入校验。 */
    PENDING,

    /** 已检查·待导入：预检查通过；整单闸门触发时对用户展示为「未导入」。 */
    CHECKED,

    /** 预检查未过：本地格式/表内重复/远端业务校验违规，该行不会执行导入。 */
    SKIPPED,

    /** 完成：execute 保存成功。 */
    SUCCESS,

    /** 失败：execute 保存失败（原因见 errorMessage）。 */
    FAILED,
}
