package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.csu.mybookstore.dto.UserReadResult;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.mapper.UserMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UserService 纯单元测试：Mockito 模拟 UserMapper，构造真实 UserService，
 * 不启动 Spring / Web，也不连接数据库。
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserMapper userMapper;

    private UserService userService;

    /**
     * Lambda 条件查询会即时解析方法引用 -> 列名，需要 User 的 TableInfo 缓存。
     * 这里只为本测试类补齐必要初始化，不启动完整应用。
     */
    @BeforeAll
    static void initMybatisPlusMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = GlobalConfigUtils.defaults();
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        userService = new UserService(userMapper);
    }

    @Test
    @DisplayName("查询到用户时应正确转换为 UserReadResult")
    void findByUsername_whenFound_mapsToUserReadResult() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setDisplayName("Alice");
        user.setIsAdmin(0);
        user.setStatus(1);
        user.setPassword("$2a$10$secretHashShouldNotLeak");

        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(user);

        Optional<UserReadResult> result = userService.findByUsername("alice");

        assertThat(result).isPresent();
        UserReadResult read = result.get();
        assertThat(read.id()).isEqualTo(1L);
        assertThat(read.username()).isEqualTo("alice");
        assertThat(read.displayName()).isEqualTo("Alice");
        assertThat(read.role()).isEqualTo("CUSTOMER");
        assertThat(read.status()).isEqualTo("ENABLED");
    }

    @Test
    @DisplayName("查不到用户时应返回空 Optional")
    void findByUsername_whenNotFound_returnsEmptyOptional() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        Optional<UserReadResult> result = userService.findByUsername("ghost");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Mapper 抛出 DataAccessResourceFailureException 时应继续抛出同一个异常")
    void findByUsername_whenMapperThrows_propagatesSameException() {
        DataAccessResourceFailureException failure =
                new DataAccessResourceFailureException("db unavailable");
        when(userMapper.selectOne(any(Wrapper.class))).thenThrow(failure);

        assertThatThrownBy(() -> userService.findByUsername("alice"))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .isSameAs(failure);
    }

    // ==================== 后台用户管理守卫 ====================

    @Test
    @DisplayName("禁用账号：管理员禁用自己时拒绝，不执行 UPDATE")
    void adminUpdateStatus_disableSelf_throwsIllegalArgumentException() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 1, 1));

        assertThatThrownBy(() -> userService.adminUpdateStatus(7L, 7L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("不能禁用自己的账号");
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    @DisplayName("禁用账号：目标是最后一个启用管理员时拒绝，不执行 UPDATE")
    void adminUpdateStatus_lastEnabledAdmin_throwsIllegalArgumentException() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 1, 1));
        // 除 7 号外没有其他启用管理员
        when(userMapper.selectCount(any(Wrapper.class))).thenReturn(0L);

        assertThatThrownBy(() -> userService.adminUpdateStatus(1L, 7L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("系统至少保留一名可用管理员");
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    @DisplayName("禁用账号：目标只是普通用户时正常执行 UPDATE")
    void adminUpdateStatus_plainUser_succeeds() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 0, 1));

        userService.adminUpdateStatus(1L, 7L, false);

        verify(userMapper).updateById(any(User.class));
    }

    @Test
    @DisplayName("调整角色：取消自己的管理员时拒绝，不执行 UPDATE")
    void adminUpdateRole_demoteSelf_throwsIllegalArgumentException() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 1, 1));

        assertThatThrownBy(() -> userService.adminUpdateRole(7L, 7L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("不能取消自己的管理员权限");
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    @DisplayName("调整角色：目标是最后一个启用管理员时拒绝，不执行 UPDATE")
    void adminUpdateRole_lastEnabledAdmin_throwsIllegalArgumentException() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 1, 1));
        when(userMapper.selectCount(any(Wrapper.class))).thenReturn(0L);

        assertThatThrownBy(() -> userService.adminUpdateRole(1L, 7L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("系统至少保留一名可用管理员");
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    @DisplayName("调整角色：普通用户设为管理员时正常执行 UPDATE")
    void adminUpdateRole_promoteUser_succeeds() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, 0, 1));

        userService.adminUpdateRole(1L, 7L, true);

        verify(userMapper).updateById(any(User.class));
    }

    @Test
    @DisplayName("用户不存在时拒绝操作")
    void adminUpdateStatus_userMissing_throwsIllegalArgumentException() {
        when(userMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> userService.adminUpdateStatus(1L, 99L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("用户不存在");
    }

    /** 构造用户：isAdmin / status 均为 1=是 0=否。 */
    private static User user(Long id, Integer isAdmin, Integer status) {
        User user = new User();
        user.setId(id);
        user.setIsAdmin(isAdmin);
        user.setStatus(status);
        return user;
    }
}
