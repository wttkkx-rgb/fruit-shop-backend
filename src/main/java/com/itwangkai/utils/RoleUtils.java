package com.itwangkai.utils;

/**
 * 角色归一化工具。
 *
 * <p><b>为什么需要它</b>：{@code user.role} 这一列历史上是自由文本，种子数据里写过
 * 「管理员/运营/仓管/客服/采购/店员」六种中文值，前端又按
 * {@code manager/warehouse/customerService/operation} 四套英文 code 去匹配，
 * 两边从未对齐，导致员工表格的「职位」列全部显示「未知职位」，
 * 鉴权更是无从下手（没有任何一处代码读过这个字段）。
 *
 * <p>现在把权限模型收敛为两种角色，本类是<b>唯一的判定入口</b>：
 * <ul>
 *   <li>{@link #ADMIN}（管理员）——可进入员工管理，增删改任意员工</li>
 *   <li>{@link #EMPLOYEE}（员工）——只能改自己的姓名/头像/密码</li>
 * </ul>
 *
 * <p>归一化是<b>白名单式</b>的：只把明确表示「管理员」的写法映射为 {@link #ADMIN}，
 * 其余一切取值（包括 null、空串、未知值）一律落到 {@link #EMPLOYEE}。
 * 这样即便库里还残留旧中文值或脏数据，也不会因为「匹配不上」而被意外提权。
 */
public final class RoleUtils {

    /** 管理员角色码，也是 {@code user.role} 的推荐存储值。 */
    public static final String ADMIN = "admin";

    /** 员工角色码，也是 {@code user.role} 的推荐存储值。 */
    public static final String EMPLOYEE = "employee";

    /** 管理员中文标签，用于界面展示。 */
    public static final String ADMIN_LABEL = "管理员";

    /** 员工中文标签，用于界面展示。 */
    public static final String EMPLOYEE_LABEL = "员工";

    /**
     * 兼容历史数据的管理员别名。
     *
     * <p>只收「确实代表店长/负责人」的写法；像「运营」「仓管」这类岗位
     * 属于员工侧，不能被提权。
     */
    private static final String[] ADMIN_ALIASES = {
            ADMIN, ADMIN_LABEL, "owner", "manager", "店长"
    };

    private RoleUtils() {
    }

    /**
     * 把任意历史取值归一化为 {@link #ADMIN} 或 {@link #EMPLOYEE}。
     *
     * @param raw 原始角色值，允许为 {@code null}
     * @return 归一化后的角色码，永不为 {@code null}
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return EMPLOYEE;
        }

        String trimmed = raw.trim();

        if (trimmed.isEmpty()) {
            return EMPLOYEE;
        }

        for (String alias : ADMIN_ALIASES) {
            if (alias.equalsIgnoreCase(trimmed)) {
                return ADMIN;
            }
        }

        return EMPLOYEE;
    }

    /**
     * 是否管理员。
     *
     * @param raw 原始角色值，允许为 {@code null}
     */
    public static boolean isAdmin(String raw) {
        return ADMIN.equals(normalize(raw));
    }

    /**
     * 角色码对应的中文标签，用于日志与界面展示。
     *
     * @param raw 原始角色值，允许为 {@code null}
     */
    public static String label(String raw) {
        return isAdmin(raw) ? ADMIN_LABEL : EMPLOYEE_LABEL;
    }
}
