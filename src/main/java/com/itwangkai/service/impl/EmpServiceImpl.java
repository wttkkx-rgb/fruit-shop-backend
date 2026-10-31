package com.itwangkai.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.EmpMapper;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.pojo.RegisterRequest;
import com.itwangkai.service.EmpService;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PasswordUtils;
import com.itwangkai.utils.RoleUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class EmpServiceImpl implements EmpService {

    /** 账号允许的字符集：字母、数字、下划线、连字符，避免出现空格与特殊符号导致登录难输入。 */
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,50}$");

    private static final int PASSWORD_MIN_LENGTH = 6;

    private static final int PASSWORD_MAX_LENGTH = 64;

    private static final int NAME_MAX_LENGTH = 50;

    @Autowired
    private EmpMapper empMapper;

    @Override
    public PageBean page(Integer page, Integer pageSize, String name, String gender,
                         LocalDateTime hireDate, LocalDateTime lastLoginAt) {
        PageHelper.startPage(page, pageSize);

        List<Emp> empList = empMapper.list(name, gender, hireDate, lastLoginAt);
        Page<Emp> p = (Page<Emp>) empList;

        return new PageBean(p.getTotal(), p.getResult());
    }

    @Override
    public Map<String, Long> statistics() {
        String merchantId = MerchantContext.merchantId();

        long total = empMapper.countAll(merchantId);
        long active = empMapper.countActive(merchantId);

        return Map.of(
                "total", total,
                "activeCount", active,
                "inactiveCount", total - active,
                "adminCount", empMapper.countAdmin(merchantId));
    }

    @Override
    @Transactional
    public void add(Emp emp) {
        if (!StringUtils.hasText(emp.getUsername())) {
            throw new IllegalArgumentException("登录账号不能为空");
        }

        if (empMapper.countByUsername(emp.getUsername()) > 0) {
            throw new IllegalArgumentException("登录账号已存在：" + emp.getUsername());
        }

        // 原先密码为空时兜底成固定的 "123456"，等于给所有走 API 建号的人
        // 一个公开的默认密码。改为强制要求显式设置初始密码。
        if (!StringUtils.hasText(emp.getPassword())) {
            throw new IllegalArgumentException("新增员工必须设置初始密码");
        }

        validatePasswordLength(emp.getPassword());

        // 明文密码只用于当次摘要计算，不落库
        emp.setId(IdUtils.next("USR"));
        emp.setMerchantId(MerchantContext.merchantId());
        setPassword(emp, emp.getPassword());

        emp.setHireDate(LocalDate.now());
        emp.setLastLoginAt(LocalDateTime.now());

        if (!StringUtils.hasText(emp.getStatus())) {
            emp.setStatus("active");
        }

        empMapper.insert(emp);
    }

    @Override
    @Transactional
    public Emp register(RegisterRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("注册信息不能为空");
        }

        String username = trim(request.getUsername());
        String rawPassword = request.getPassword();
        String name = trim(request.getName());

        validateUsername(username);
        validatePassword(rawPassword, username);
        validateName(name);

        // 先查一次给出友好提示；并发下仍可能同时通过，靠 uk_user_username 唯一索引兜底，
        // 见下方 catch DuplicateKeyException —— 只做前置查询是不够的
        if (empMapper.countByUsername(username) > 0) {
            throw new IllegalArgumentException("该登录账号已被注册，请换一个");
        }

        // 从零构造，不接收任何来自请求的 id / merchantId / role / status / hireDate：
        //   role  —— 固定 employee，注册通道永远不能产出管理员，否则就是自助提权
        //   status—— 固定 active（库内默认值也是 active，这里显式写出来避免依赖默认值）
        //   id    —— 服务端生成，且 IdUtils 已修掉「同毫秒重复」的历史缺陷
        //   merchantId —— 取自请求上下文；注册接口未登录，落到单商家演示兜底值 MERCHANT0001
        Emp emp = new Emp();
        emp.setId(IdUtils.next("USR"));
        emp.setMerchantId(MerchantContext.merchantId());
        emp.setUsername(username);
        emp.setName(name);
        // 注册表单没有性别字段，而 gender 是 NOT NULL，显式给 'unknown'
        // 与前端「新增员工」的取值保持一致
        emp.setGender("unknown");

        // 明文密码只参与当次摘要计算，不落库
        setPassword(emp, rawPassword);

        emp.setRole(RoleUtils.EMPLOYEE);
        emp.setStatus("active");
        emp.setHireDate(LocalDate.now());
        // 注册即视为「尚未登录」，last_login_at 留空，由首次登录时写入
        emp.setLastLoginAt(null);

        try {
            empMapper.insert(emp);
        } catch (DuplicateKeyException e) {
            // 并发注册同一账号时前置查询会同时通过，最终由唯一索引裁决
            throw new IllegalArgumentException("该登录账号已被注册，请换一个");
        }

        // 回显对象里不能带密码相关信息
        emp.setPassword(null);
        emp.setPasswordSalt(null);
        emp.setPasswordHash(null);

        return emp;
    }

    private void validateUsername(String username) {
        if (!StringUtils.hasText(username)) {
            throw new IllegalArgumentException("登录账号不能为空");
        }

        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new IllegalArgumentException("登录账号需为 3~50 位字母、数字、下划线或连字符");
        }
    }

    private void validatePassword(String rawPassword, String username) {
        validatePasswordLength(rawPassword);

        if (StringUtils.hasText(username) && rawPassword.equalsIgnoreCase(username)) {
            throw new IllegalArgumentException("登录密码不能与登录账号相同");
        }
    }

    /**
     * 密码强度校验（长度与空值）。
     *
     * <p>新增员工、自助注册、修改密码三条通道都必须调用本方法。改密通道曾绕过它，
     * 结果能把密码设成 1 位并立刻登录成功。
     */
    private void validatePasswordLength(String rawPassword) {
        if (!StringUtils.hasText(rawPassword)) {
            throw new IllegalArgumentException("登录密码不能为空");
        }

        if (rawPassword.length() < PASSWORD_MIN_LENGTH || rawPassword.length() > PASSWORD_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "登录密码长度需为 " + PASSWORD_MIN_LENGTH + "~" + PASSWORD_MAX_LENGTH + " 位");
        }
    }

    private void validateName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("请填写姓名或昵称");
        }

        if (name.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("姓名或昵称不能超过 " + NAME_MAX_LENGTH + " 个字符");
        }
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    @Transactional
    public void delete(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的员工");
        }

        int affected = empMapper.delete(ids);

        // DELETE 影响 0 行 = 一个都没删掉（id 写错 / 早已被删）。
        // 不检查的话接口会返回 success，前端刷新后才发现数据还在。
        if (affected == 0) {
            throw new IllegalArgumentException("未删除任何员工，请确认所选员工是否已被删除");
        }
    }

    @Override
    public Emp getById(String id) {
        return empMapper.getById(id);
    }

    @Override
    @Transactional
    public void update(Emp emp) {
        if (emp == null || !StringUtils.hasText(emp.getId())) {
            throw new IllegalArgumentException("员工 id 不能为空");
        }

        // 先确认目标行真的存在：否则 UPDATE 影响 0 行，接口照样返回 success，
        // 前端会以为改成功了 —— 重置密码场景下这尤其危险（提示已重置，密码其实没变）。
        if (empMapper.getById(emp.getId()) == null) {
            throw new IllegalArgumentException("员工不存在：" + emp.getId());
        }

        // 若前端提交了新密码，则重新生成 BCrypt 摘要；否则不动密码字段
        if (StringUtils.hasText(emp.getPassword())) {
            // 改密通道与新增 / 注册共用同一套长度规则。
            // 之前这里漏了校验，导致 1 位密码也能写入并立即用于登录。
            validatePasswordLength(emp.getPassword());

            setPassword(emp, emp.getPassword());

            // 密码是「本人在知道新密码的前提下」改的，强制改密到此解除。
            // 管理员重置走的是 resetPassword()，那条路径置 true，与此互补。
            emp.setMustChangePassword(false);
        } else {
            emp.setPasswordSalt(null);
            emp.setPasswordHash(null);
        }

        empMapper.update(emp);
    }

    @Override
    @Transactional
    public String resetPassword(String id) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("员工 id 不能为空");
        }

        // 先确认目标行存在：UPDATE 影响 0 行时接口照样返回 success，
        // 会出现「管理员看到临时密码、员工却登不上」的假成功。
        if (empMapper.getById(id) == null) {
            throw new IllegalArgumentException("员工不存在：" + id);
        }

        String temporaryPassword = PasswordUtils.generateTemporaryPassword();

        // 只填改密相关的三个字段：name / role / status 全为 null，
        // XML 的 <if> 会把它们跳过，不会顺手把别人的资料刷掉。
        Emp patch = new Emp();
        patch.setId(id);
        setPassword(patch, temporaryPassword);
        patch.setMustChangePassword(true);

        empMapper.update(patch);

        return temporaryPassword;
    }

    /**
     * 写入 BCrypt 密码摘要：{@code password_hash} 存 BCrypt 哈希（自带随机盐），
     * {@code password_salt} 存空串——列本身 NOT NULL，空串标记「非旧算法账号」，
     * 与 {@code $2} 前缀判别互为印证。
     *
     * <p>明文密码只参与当次摘要计算，方法返回时实体上不再保留明文。
     */
    private void setPassword(Emp emp, String rawPassword) {
        emp.setPasswordHash(PasswordUtils.bcrypt(rawPassword));
        emp.setPasswordSalt("");
        emp.setPassword(null);
    }

    /**
     * <p>登录校验。密码比对已从 SQL 挪到 Java 侧（BCrypt 无法用单一 SQL 函数完成），
     * 顺带获得两个改进：明文密码不再进 SQL 文本（避免进入慢查询日志/网络抓包），
     * 且用户名不存在与密码错误都走同一条「取不到用户」路径，不额外暴露账号是否存在。
     *
     * <p><b>存量账号透明迁移</b>：库内旧摘要是 SHA-256(盐+明文)。用旧算法校验通过的
     * 账号，当场用 BCrypt 重写摘要并清空盐值——用户无感知，登录一次迁移一个，
     * 不需要停机刷库。新写入路径（注册/建号/改密/重置）一律直接 BCrypt。
     */
    @Override
    @Transactional
    public Emp login(Emp emp) {
        if (emp == null
                || !StringUtils.hasText(emp.getUsername())
                || !StringUtils.hasText(emp.getPassword())) {
            throw new IllegalArgumentException("请输入账号和密码");
        }

        Emp stored = empMapper.getByUsername(emp.getUsername());

        if (stored == null) {
            return null;
        }

        String rawPassword = emp.getPassword();
        String storedHash = stored.getPasswordHash();
        boolean legacy = !PasswordUtils.isBcrypt(storedHash);

        boolean matched = legacy
                ? PasswordUtils.matchesLegacy(rawPassword, stored.getPasswordSalt(), storedHash)
                : PasswordUtils.matchesBcrypt(rawPassword, storedHash);

        if (!matched) {
            return null;
        }

        // 旧算法校验通过：原地升级为 BCrypt。两个账号并发登录同一账号时
        // 会各写一个哈希，但都是同一明文的合法摘要，后写覆盖先写，无一致性风险。
        if (legacy) {
            Emp upgrade = new Emp();
            upgrade.setId(stored.getId());
            setPassword(upgrade, rawPassword);

            empMapper.update(upgrade);
        }

        empMapper.updateLastLoginAt(stored.getId(), LocalDateTime.now());

        // 清空敏感字段，避免被序列化返回给前端
        stored.setPassword(null);
        stored.setPasswordSalt(null);
        stored.setPasswordHash(null);

        return stored;
    }
}
