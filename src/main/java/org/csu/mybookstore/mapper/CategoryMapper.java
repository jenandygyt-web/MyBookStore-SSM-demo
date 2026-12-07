package org.csu.mybookstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Update;
import org.csu.mybookstore.entity.Category;

/**
 * 商品分类 Mapper：继承 BaseMapper&lt;Category&gt; 后即可使用 insert / selectById /
 * selectList / updateById / deleteById 等内置方法；
 * 后台新增/编辑走手写 SQL，因为要显式写 parent_key（见下方注释）。
 */
@Mapper
public interface CategoryMapper extends BaseMapper<Category> {

    /**
     * 新增分类：手写 INSERT 显式写 parent_key = COALESCE(parentId, 0)。
     * 为什么不用 BaseMapper.insert：实体上 parent_key 的 insertStrategy 是 NEVER，
     * 通用插入永远不写 parent_key，数据库唯一索引 (parent_key, name) 就形同虚设；
     * 显式写 0（一级分类）或父 id（二级分类）后，新增数据的同级重名才能被 DB 层拦住。
     * 已知不一致：种子数据里既有 6 个一级分类的 parent_key 仍是 NULL（不回填，属改数据，超出 M6 范围），
     * 因此一级分类重名在 DB 层依然拦不住，只能靠 Service 层 count 查询拦截。
     * create_at / update_at 由数据库 DEFAULT CURRENT_TIMESTAMP 填充。
     */
    @Insert("""
            INSERT INTO category (code, parent_id, parent_key, name, sort_order)
            VALUES (#{code}, #{parentId}, COALESCE(#{parentId}, 0), #{name}, #{sortOrder})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertWithParentKey(Category category);

    /**
     * 编辑分类：code 创建后不可改，SQL 不更新 code；
     * parent_key 随 parent_id 同步改写，保证唯一索引在改父级/改名后依然生效。
     * update_at 显式传参：category 表的 update_at 没有 ON UPDATE CURRENT_TIMESTAMP，不会自动刷新。
     */
    @Update("""
            UPDATE category
            SET parent_id = #{parentId},
                parent_key = COALESCE(#{parentId}, 0),
                name = #{name},
                sort_order = #{sortOrder},
                update_at = #{updateAt}
            WHERE id = #{id}
            """)
    int updateWithParentKey(Category category);

}