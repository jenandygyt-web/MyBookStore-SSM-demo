-- 种子数据：6 个分类、15 本演示图书、1 个管理员账号
-- 使用方法：先执行 schema.sql 建库建表，再执行本脚本；可重复执行
use MyBookStore;

-- 分类（一级分类，固定 id 方便商品引用）
insert ignore into `category` (`id`, `code`, `parent_id`, `parent_key`, `name`, `sort_order`) values
(1, 'lit',  null, null, '文学小说',   1),
(2, 'tech', null, null, '计算机技术', 2),
(3, 'hist', null, null, '历史人文',   3),
(4, 'biz',  null, null, '经济管理',   4),
(5, 'kids', null, null, '少儿读物',   5),
(6, 'art',  null, null, '艺术生活',   6)
as new on duplicate key update `name` = new.`name`, `sort_order` = new.`sort_order`;

-- 演示图书（首页/分类页数据源）
-- cover_image 指向 static/images/books/<sku>/cover.jpg；
-- 缺图的 SKU 页面会自动回退到 CSS 绘制的书封，所以这里可以安全地先写路径。
insert into `product` (`sku`, `category_id`, `name`, `author`, `price`, `stock`, `description`, `cover_image`, `on_sale`, `sort_order`) values
('BK-001', 1, '活着', '余华', 28.00, 126, '《活着》讲述了福贵的一生：从富家少爷到一无所有，亲人一个个离去，他仍与一头老牛平静地活着。余华用极简的笔触，写出了人如何承受苦难，又如何与命运和解。', 'images/books/BK-001/cover.jpg', 1, 1),
('BK-002', 1, '百年孤独', '加西亚·马尔克斯', 55.00, 88, '马孔多小镇上，布恩迪亚家族七代人的命运在循环中展开。马尔克斯用瑰丽的想象，写尽孤独、爱情与遗忘，也写尽拉丁美洲的百年沧桑。', 'images/books/BK-002/cover.jpg', 1, 2),
('BK-003', 1, '挪威的森林', '村上春树', 42.00, 64, '三十七岁的渡边在飞机上听到披头士的《挪威的森林》，回忆被拉回六十年代末的东京。直子、绿子、木月……那些在青春里走散的人，重新浮现。', 'images/books/BK-003/cover.jpg', 1, 3),
('BK-004', 2, '深入理解计算机系统（原书第3版）', 'Randal E. Bryant', 139.00, 42, '本书从程序员的角度讲解计算机系统：数据表示、汇编、处理器、存储层次、链接、异常控制流、虚拟内存、并发与网络编程，被誉为“计算机科学入门第一书”。', 'images/books/BK-004/cover.jpg', 1, 4),
('BK-005', 2, '代码整洁之道', 'Robert C. Martin', 69.00, 73, '本书给出编写整洁代码的原则与实践：有意义的命名、短小的函数、恰当的注释、清晰的错误处理与单元测试。它不是风格指南，而是一份职业态度。', 'images/books/BK-005/cover.jpg', 1, 5),
('BK-006', 2, 'Java 核心技术 卷I（第12版）', 'Cay S. Horstmann', 149.00, 56, '从基本语法到面向对象、泛型、集合、lambda 与并发，本书系统讲解了 Java SE 的核心知识，并配有大量可直接运行的示例。', 'images/books/BK-006/cover.jpg', 1, 6),
('BK-007', 3, '万历十五年', '黄仁宇', 36.00, 96, '1587年，表面上四海升平，实则种种积弊已成。黄仁宇以万历皇帝、张居正、海瑞、戚继光、李贽等人的命运为线索，写出明代政治与制度的深层困境。', 'images/books/BK-007/cover.jpg', 1, 7),
('BK-008', 3, '人类简史', '尤瓦尔·赫拉利', 68.00, 134, '十万年前，地球上至少有六个人种，为什么最后只剩下我们？赫拉利用“认知革命、农业革命、科学革命”三条线索，重述智人如何凭借虚构故事统治世界。', 'images/books/BK-008/cover.jpg', 1, 8),
('BK-009', 3, '中国历代政治得失', '钱穆', 32.00, 70, '本书由钱穆先生五次演讲整理而成，以汉、唐、宋、明、清五代为纲，讲政府组织、考试选举、赋税兵役，指出制度必须与人事相配合。', 'images/books/BK-009/cover.jpg', 1, 9),
('BK-010', 4, '原则', '瑞·达利欧', 98.00, 45, '达利欧把四十多年的决策经验提炼成一套可复用的原则：极度求真、极度透明、创意择优。书中既有方法论，也有他反复失败后总结的教训。', 'images/books/BK-010/cover.jpg', 1, 10),
('BK-011', 4, '穷查理宝典', '彼得·考夫曼', 88.00, 38, '本书收录了芒格的演讲、文章与访谈，系统呈现他的多元思维模型、逆向思考与人类误判心理学，是理解长期主义的入门读物。', 'images/books/BK-011/cover.jpg', 1, 11),
('BK-012', 5, '小王子', '圣埃克苏佩里', 32.00, 210, '飞行员在撒哈拉沙漠遇见来自 B-612 星球的小王子。玫瑰、狐狸、国王与点灯人，构成了一则关于爱、责任与告别的寓言。', 'images/books/BK-012/cover.jpg', 1, 12),
('BK-013', 5, '夏洛的网', 'E.B.怀特', 25.00, 160, '在朱克曼家的谷仓里，小猪威尔伯和蜘蛛夏洛成为朋友。当威尔伯面临被宰杀的命运，夏洛用蛛网织出一个个奇迹般的词。', 'images/books/BK-013/cover.jpg', 1, 13),
('BK-014', 6, '美的历程', '李泽厚', 58.00, 52, '李泽厚以十个章节勾勒中国审美意识的历史：青铜饕餮、魏晋风度、盛唐之音、宋元山水……把艺术放回社会与思想的脉络中理解。', 'images/books/BK-014/cover.jpg', 1, 14),
('BK-015', 6, '艺术的故事', '贡布里希', 280.00, 24, '贡布里希用清晰而优雅的语言讲述从史前到当代的艺术历程，强调“没有大写的艺术，只有艺术家”。全书配以大量高清图版，是艺术史入门的不二之选。', 'images/books/BK-015/cover.jpg', 1, 15)
as new on duplicate key update
  `category_id` = new.`category_id`, `name` = new.`name`, `author` = new.`author`,
  `price` = new.`price`, `stock` = new.`stock`, `description` = new.`description`,
  `on_sale` = new.`on_sale`, `sort_order` = new.`sort_order`;

-- 兼容旧库：display_name 是用户模块后来新增的列，
-- 老版本 schema 建出的 user 表没有它，这里补一次，重复执行不会报错。
set @has_display_name = (
  select count(*) from information_schema.columns
  where table_schema = database() and table_name = 'user' and column_name = 'display_name'
);
set @ddl = if(@has_display_name = 0,
  'alter table `user` add column `display_name` varchar(50) default null after `username`',
  'select 1');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

-- 管理员账号：admin / admin123（BCrypt 散列）
-- create_at / update_at 显式赋值：老库这两列可能没有 DEFAULT CURRENT_TIMESTAMP，
-- 不写会直接报 1364，写上则新旧库都能跑。
insert into `user` (`username`, `display_name`, `password`, `status`, `is_admin`, `phone`, `email`, `create_at`, `update_at`) values
('admin', '管理员', '$2a$10$i/5yCaFv/PT2OPYQqdRsYeAZwx1dyjr1yyY3aU.egu72uv1OMwvZ6', 1, 1, null, 'admin@mybookstore.local', now(), now())
as new on duplicate key update `display_name` = new.`display_name`, `password` = new.`password`, `status` = 1, `is_admin` = 1;