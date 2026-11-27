package cc.miaooo.waves.common.security.scanfixture

import cc.miaooo.waves.common.security.BasePermission

enum class ScannedFixturePermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "fixture",
    override val group: String = "包扫描",
) : BasePermission {
    MENU_READ("fixture:menu:read", "查看扫描菜单"),
    MENU_WRITE("fixture:menu:write", "编辑扫描菜单"),
}
