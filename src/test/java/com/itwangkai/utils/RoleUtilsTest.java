package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色归一化回归。
 *
 * <p>核心断言只有一条：<b>只有明确表示「管理员」的写法才归一化为 admin，
 * 其余一切（包括历史岗位名、空值、脏数据）都必须落到 employee</b>。
 * 这条被破坏的表现是「员工被当成管理员」，属于提权漏洞，不是显示问题。
 */
class RoleUtilsTest {

    @Test
    void 管理员的各种历史写法都归一化为admin() {
        String[] inputs = {"admin", "ADMIN", "Admin", "管理员", "owner", "manager", "店长", "  admin  "};

        for (String input : inputs) {
            assertEquals(RoleUtils.ADMIN, RoleUtils.normalize(input), "输入=" + input);
            assertTrue(RoleUtils.isAdmin(input), "输入=" + input);
        }
    }

    @Test
    void 历史岗位名一律落为employee() {
        // 这些是种子数据里真实出现过的岗位名，它们都是员工侧，不能被提权
        String[] inputs = {"employee", "运营", "仓管", "客服", "采购", "店员", "warehouse"};

        for (String input : inputs) {
            assertEquals(RoleUtils.EMPLOYEE, RoleUtils.normalize(input), "输入=" + input);
            assertFalse(RoleUtils.isAdmin(input), "输入=" + input);
        }
    }

    @Test
    void 空值与未知值落到employee而不是放行() {
        // fail-closed：判定不出来时按最小权限处理
        String[] inputs = {null, "", "   ", "临时工", "root"};

        for (String input : inputs) {
            assertEquals(RoleUtils.EMPLOYEE, RoleUtils.normalize(input), "输入=" + input);
            assertFalse(RoleUtils.isAdmin(input), "输入=" + input);
        }
    }

    @Test
    void normalize永不返回null() {
        assertEquals(RoleUtils.EMPLOYEE, RoleUtils.normalize(null));
        assertEquals(RoleUtils.EMPLOYEE, RoleUtils.normalize(""));
    }

    @Test
    void 标签按归一化结果给出中文() {
        assertEquals(RoleUtils.ADMIN_LABEL, RoleUtils.label("管理员"));
        assertEquals(RoleUtils.ADMIN_LABEL, RoleUtils.label("admin"));
        assertEquals(RoleUtils.EMPLOYEE_LABEL, RoleUtils.label("仓管"));
        assertEquals(RoleUtils.EMPLOYEE_LABEL, RoleUtils.label(null));
    }
}
