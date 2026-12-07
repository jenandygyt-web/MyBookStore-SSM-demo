package org.csu.mybookstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.csu.mybookstore.entity.Product;

import java.time.LocalDateTime;

/**
 * 商品 Mapper：继承 BaseMapper&lt;Product&gt; 后即可使用 insert / selectById /
 * selectList / updateById / deleteById 等内置方法；
 * 后台写操作走手写 SQL（乐观锁 version + 1 与 update_at 同步维护）。
 */
@Mapper
public interface ProductMapper extends BaseMapper<Product> {

    /**
     * 编辑商品：乐观锁条件 UPDATE，version 不匹配影响行数为 0，调用方提示「已被修改」。
     * sku 创建后不可改，SQL 不更新 sku；cover_image 为空时由 Service 回填默认占位图。
     * update_at 显式传参：product 表的 update_at 没有 ON UPDATE CURRENT_TIMESTAMP，不会自动刷新。
     */
    @Update("""
            UPDATE product
            SET name = #{name},
                author = #{author},
                category_id = #{categoryId},
                price = #{price},
                stock = #{stock},
                description = #{description},
                cover_image = #{coverImage},
                on_sale = #{onSale},
                sort_order = #{sortOrder},
                version = version + 1,
                update_at = #{updateAt}
            WHERE id = #{id} AND version = #{version}
            """)
    int updateWithVersion(Product product);

    /** 上下架：一条 UPDATE 改 on_sale 并 version + 1，不做「先查再改」。 */
    @Update("""
            UPDATE product
            SET on_sale = #{onSale}, version = version + 1, update_at = #{updateAt}
            WHERE id = #{id}
            """)
    int toggleOnSale(@Param("id") Long id, @Param("onSale") Integer onSale,
                     @Param("updateAt") LocalDateTime updateAt);

    /** 改库存：stock >= 0 由 Service 校验（product_check_4），version 同步 +1 保持乐观锁口径。 */
    @Update("""
            UPDATE product
            SET stock = #{stock}, version = version + 1, update_at = #{updateAt}
            WHERE id = #{id}
            """)
    int updateStock(@Param("id") Long id, @Param("stock") Integer stock,
                    @Param("updateAt") LocalDateTime updateAt);

}