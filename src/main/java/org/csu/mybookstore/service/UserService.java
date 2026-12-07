package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.csu.mybookstore.dto.UserReadResult;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 用户服务：前台只读查询与管理员的列表、禁用/启用、角色调整。
 */
@Service
public class UserService {

    /** 用户列表每页条数 */
    private static final int PAGE_SIZE = 10;

    private final UserMapper userMapper;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /**
     * 按登录名查询用户展示信息。
     * 使用 Lambda 条件查询，只select五个展示字段，不读取密码散列；
     * 用户不存在返回空 Optional，数据访问异常继续向上抛出。
     */
    public Optional<UserReadResult> findByUsername(String username) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(User::getId, User::getUsername, User::getDisplayName, User::getIsAdmin, User::getStatus)
                .eq(User::getUsername, username);
        User user = userMapper.selectOne(wrapper);
        return Optional.ofNullable(user).map(UserService::toReadResult);
    }

    /**
     * 把实体里 tinyint 语义的 isAdmin / status 映射为对外的 ADMIN/CUSTOMER 与 ENABLED/DISABLED。
     */
    private static UserReadResult toReadResult(User user) {
        return new UserReadResult(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                Integer.valueOf(1).equals(user.getIsAdmin()) ? "ADMIN" : "CUSTOMER",
                Integer.valueOf(1).equals(user.getStatus()) ? "ENABLED" : "DISABLED");
    }

    /** 按 id 查用户（完整实体），供后台订单展示下单人；不存在返回空 Optional。 */
    public Optional<User> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(userMapper.selectById(id));
    }

    /**
     * 批量取用户：一次 in 查询后按 id 组装，避免订单列表逐行查用户名造成 N+1；
     * 只取 id/username/displayName 三个展示字段，不把密码散列读进内存。
     */
    public Map<Long, User> mapByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<User>()
                .select(User::getId, User::getUsername, User::getDisplayName)
                .in(User::getId, ids);
        return userMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(User::getId, user -> user, (a, b) -> a));
    }

    /**
     * 分页查询用户：keyword 为空查全部，否则按登录名/昵称模糊匹配；
     * 只取展示字段，不把密码散列读进列表。
     */
    public Page<User> page(String keyword, int pageNo) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<User>()
                .select(User::getId, User::getUsername, User::getDisplayName,
                        User::getIsAdmin, User::getStatus, User::getPhone, User::getEmail,
                        User::getCreateAt, User::getUpdateAt)
                .orderByDesc(User::getCreateAt)
                .orderByDesc(User::getId);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(User::getUsername, trimmed)
                    .or().like(User::getDisplayName, trimmed));
        }
        return userMapper.selectPage(new Page<>(Math.max(1, pageNo), PAGE_SIZE), wrapper);
    }

    /** 禁用/启用账号：status 1=启用 0=禁用；用户不存在抛 IllegalArgumentException。 */
    @Transactional
    public void updateStatus(Long userId, boolean enabled) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        user.setStatus(enabled ? 1 : 0);
        user.setUpdateAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    /** 调整管理员角色：isAdmin 1=管理员 0=普通用户；用户不存在抛 IllegalArgumentException。 */
    @Transactional
    public void updateRole(Long userId, boolean admin) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        user.setIsAdmin(admin ? 1 : 0);
        user.setUpdateAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    // ==================== 后台用户管理（带守卫） ====================

    /** 后台用户分页：与前台 page 同一套查询，语义化命名，避免后台直接依赖前台方法。 */
    public Page<User> adminPage(String keyword, int pageNo) {
        return page(keyword, pageNo);
    }

    /**
     * 后台禁用/启用账号（带三条守卫，防止管理员把自己关在门外）：
     * 1. 不能禁用自己的账号；
     * 2. 不能把「最后一个可用管理员」禁用，系统至少保留一名可用管理员；
     * 3. 用户不存在拒绝操作。
     * 目标用户不存在抛 IllegalArgumentException（Controller 转 flash）。
     */
    @Transactional
    public void adminUpdateStatus(Long operatorId, Long userId, boolean enabled) {
        User user = requireUser(userId);
        // 守卫 1：不能禁自己——自己把自己禁用后无法再登录恢复
        if (!enabled && operatorId != null && operatorId.equals(userId)) {
            throw new IllegalArgumentException("不能禁用自己的账号");
        }
        // 守卫 2：目标如果是「最后一个启用的管理员」，禁用后系统将无人可用后台
        if (!enabled && isEnabledAdmin(user) && countEnabledAdminsExcept(userId) == 0) {
            throw new IllegalArgumentException("系统至少保留一名可用管理员");
        }
        user.setStatus(enabled ? 1 : 0);
        user.setUpdateAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    /**
     * 后台调整管理员角色（与禁用共用三条守卫，语义对齐）：
     * 1. 不能取消自己的管理员权限；
     * 2. 不能把「最后一个可用管理员」降级，系统至少保留一名可用管理员；
     * 3. 用户不存在拒绝操作。
     */
    @Transactional
    public void adminUpdateRole(Long operatorId, Long userId, boolean admin) {
        User user = requireUser(userId);
        // 守卫 1：不能取消自己的管理员——否则自己会失去后台访问权
        if (!admin && operatorId != null && operatorId.equals(userId)) {
            throw new IllegalArgumentException("不能取消自己的管理员权限");
        }
        // 守卫 2：目标如果是「最后一个启用的管理员」，降级后系统将无人可用后台
        if (!admin && isEnabledAdmin(user) && countEnabledAdminsExcept(userId) == 0) {
            throw new IllegalArgumentException("系统至少保留一名可用管理员");
        }
        user.setIsAdmin(admin ? 1 : 0);
        user.setUpdateAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    /** 用户必须存在，否则抛带友好文案的异常。 */
    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        return user;
    }

    /** 是否「启用状态的管理员」：只有这类账号参与后台，守卫只需保护它们。 */
    private static boolean isEnabledAdmin(User user) {
        return Integer.valueOf(1).equals(user.getIsAdmin()) && Integer.valueOf(1).equals(user.getStatus());
    }

    /** 除指定用户外的启用管理员数量：为 0 说明它是最后一个可用管理员。 */
    private long countEnabledAdminsExcept(Long userId) {
        return userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getIsAdmin, 1)
                .eq(User::getStatus, 1)
                .ne(User::getId, userId));
    }

}
