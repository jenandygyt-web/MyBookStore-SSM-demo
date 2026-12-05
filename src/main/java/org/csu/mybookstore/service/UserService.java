package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.csu.mybookstore.dto.UserReadResult;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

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

}
