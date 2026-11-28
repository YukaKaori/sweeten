# 商品图清单（每款商品一张）

> 2026-11-01 从品牌甜品拼图中裁出，作为 17 款演示商品各自的**过渡商品图**。
> **状态：仅本地素材，尚未上传 OSS，也没有写入任何商品记录。** 商城仍处于"全站统一图"模式（`frontend/.env` 中 `VITE_PRODUCT_IMAGE_UNIFORM=true`），线上显示不受影响。

## 1. 来源

拼图不在仓库内，位于工作区 `sweeten-visual-library/`（仓库同级目录），裁图时未改动。

| 代号 | 文件 | 尺寸 | SHA-256 | 用途 |
|---|---|---|---|---|
| menu | `喜甜烘焙菜单甜品集-2.png` | 1536×1024 | `f8576dfcdfe30232b25bf2183ff569eef6cd2735a488cb0008463d5067651354` | 带中文品名的菜单板，17 款与种子数据**逐字一致**，作为识别依据 |
| grid | `喜甜甜点美食目录_grid-1.png` | 1536×1024 | `150906ae240bbb31acec3dace3d1cc71ad3288628223823e47311ba09b6712a3` | 无文字的目录拼图，商品与顺序同 menu，格子接近正方形 |
| — | `喜甜烘焙品牌甜点拼贴.png` | 1536×1024 | `d9635d7bcb41f068526d074e3674c85bbc8e022dd7c0513af5fa732fc41a02e7` | 品牌场景拼贴（门店、包装等），只有可颂与咖啡能对应商品，且可颂被画面边缘截断，**未采用** |

取舍规则：先用 menu（有品名，可直接核对身份）。以下情况改用 grid：menu 的格子裁不出完整商品的正方形图（烘焙一行约 2:1，两款饮品过窄）；或两者是同一商品而 grid 分辨率更高（甜点一行）。可颂、肉松面包、脏脏包、拿铁、橙汁、美式咖啡、舒芙蕾、布丁、两款冰淇淋均为一眼可辨认的单品。
裁剪框都在单个格子的画面区内：不含格子间白边、品名条和相邻商品，原始像素直接保存为 PNG，没有缩放、修饰或补画。

## 2. 商品 ↔ 图片对照

- **商品身份**：以 `backend/sql/seed/orders_and_dessert.sql` 中的 `name` 为准（`dessert.uk_name` 唯一键）。
- **ID**：新库按种子插入顺序为 1–17，与 `backend/sql/migrations/2026-10-12_order_stock_and_images.sql` 回滚注释记录的本机库快照一致。各环境 ID 可能不同，未连接数据库核对，**更新时请按 `name` 匹配**。
- **当前 `image`**：17 款都是同一张草莓奶油蛋糕 `https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/2026/10/5f6bcc06-e40d-46af-9200-78a8c143e842.png`（即本目录 `strawberrycake.png`）。
- 裁剪框为源图像素坐标 `x0,y0,x1,y1`（右、下边界不含）。

| # | 商品（种子名） | 分类 | 文件 | 来源 | 裁剪框 | 像素 | SHA-256（前 16 位） | 选用理由 |
|---|---|---|---|---|---|---|---|---|
| 1 | 草莓慕斯蛋糕 | cake | `strawberry_mousse_cake.png` | menu | 4,161,251,408 | 247 | `95440a2c651a655c` | 只有这一版是慕斯；grid 与现用图都是奶油海绵蛋糕 |
| 2 | 提拉米苏 | cake | `tiramisu.png` | menu | 264,161,511,408 | 247 | `70666602765578a0` | 两个来源都有一枚旧版标志巧克力牌（见 §3） |
| 3 | 巧克力熔岩蛋糕 | cake | `chocolate_lava_cake.png` | menu | 519,161,766,408 | 247 | `811dfc0248705f1e` | grid 版有旧标志巧克力牌 |
| 4 | 芒果千层蛋糕 | cake | `mango_crepe_cake.png` | menu | 773,161,1020,408 | 247 | `2683b0d76015c6d5` | — |
| 5 | 红丝绒蛋糕 | cake | `red_velvet_cake.png` | menu | 1029,161,1276,408 | 247 | `b767e5c6d82e5759` | grid 版有旧标志巧克力牌 |
| 6 | 法式可颂 | bread | `croissant.png` | grid | 0,430,263,693 | 263 | `c6f952ab2c84a5c8` | menu 格子约 2:1，正方形会切掉两端 |
| 7 | 全麦吐司 | bread | `whole_wheat_toast.png` | menu | 452,456,658,662 | 206 | `bc643a285862574b` | grid 是白吐司整条，看不出全麦；本图以前面一片为主体，后面两片右侧出框 |
| 8 | 肉松面包 | bread | `meat_floss_bread.png` | grid | 528,446,768,686 | 240 | `6032de25013ef18f` | menu 是两个面包并排，正方形放不下 |
| 9 | 脏脏包 | bread | `dirty_bread.png` | grid | 774,446,1017,689 | 243 | `6024f92d0bf1876d` | menu 版正方形会切掉两侧；grid 为可可粉巧克力面包 |
| 10 | 抹茶拿铁 | drink | `matcha_latte.png` | grid | 1023,437,1279,693 | 256 | `51c9696a79a802d1` | grid 更清晰，三款饮品风格一致 |
| 11 | 鲜榨橙汁 | drink | `orange_juice.png` | grid | 1285,440,1535,690 | 250 | `8754b5426d3ad12f` | menu 格子过窄，杯沿装饰与杯底贴边 |
| 12 | 美式咖啡 | drink | `americano_coffee.png` | grid | 0,709,267,976 | 267 | `6189f024f3abbcdc` | menu 格子过窄，杯子上下贴边 |
| 13 | 蓝莓芝士蛋糕 | dessert | `blueberry_cheesecake.png` | menu | 1283,161,1530,408 | 247 | `cf5cd3d2b070030d` | — |
| 14 | 舒芙蕾 | dessert | `souffle.png` | grid | 322,709,589,976 | 267 | `a4fef24291b0cc70` | grid 更清晰（menu 243） |
| 15 | 焦糖布丁 | dessert | `caramel_pudding.png` | grid | 647,709,914,976 | 267 | `d8a8c283441f4cbd` | grid 更清晰（menu 225）；旧 OSS 文件名 `creme_brulee` 不准确，已改名 |
| 16 | 香草冰淇淋 | icecream | `vanilla_icecream.png` | grid | 942,709,1209,976 | 267 | `4653c2411664daee` | grid 更清晰（menu 225） |
| 17 | 抹茶冰淇淋 | icecream | `matcha_icecream.png` | grid | 1248,709,1515,976 | 267 | `633893162c9cef98` | grid 更清晰（menu 202） |

文件名沿用 2026-10-12 之前 OSS `dessert-images/*.jpg` 的命名（那批对象已 404），只把 `creme_brulee` 改为 `caramel_pudding`。

## 3. 质量与已知限制

- **分辨率低**：边长 206–267 px（源图本身就是 17 格拼图）。列表卡片、购物车、后台缩略图够用；商品详情页按 600 CSS px 显示，会明显放大发虚。这些图只适合作过渡，正式上线前应换成 ≥1200 px 的实拍图。
- `tiramisu.png` 的巧克力牌上是**旧版**"微笑托樱桃"标志，不是现行的双叶托心标志（`public/brand/`）。两个来源都有，无法在不补画的前提下去掉。
- `croissant.png` 右端在原拼图格子里就被截断了一点；`whole_wheat_toast.png` 后面两片在画面右侧出框。
- 全部为方图，与前端 `ProductImg` 的 1:1 取景一致（精选卡片 4:5 会裁去左右各约 10%）。

## 4. 上线还需要做的（需要授权）

1. **上传到 OSS**：走现有的 `POST /upload`。需要员工令牌，并有 `dessert:dessert:create/update` 或 `emp:emp:create/update` 之一的权限。接口按文件头识别 PNG，上限 5 MB，返回 `https://<bucket>.<endpoint 主机>/<yyyy/MM>/<uuid>.png`，对象带 `Cache-Control: public, max-age=31536000, immutable`。逐个记录返回的地址，并抽查能否访问、`?x-oss-process=image/resize,w_320/format,webp` 能否缩放。
2. **写回商品记录**（二选一）：
   - 在工作台「甜品管理」逐个编辑并上传。注意编辑表单会把库存当时的绝对值一起写回，营业期间操作可能覆盖期间产生的扣减。请在无订单时段操作。
   - 或者按 `name` 只更新 `image` 列（下方模板）。执行前先备份。执行后 `sweeten:dessert:list` 缓存最多 10 分钟才过期，也可以通过任一甜品写接口立即清除。
3. **同步仓库**：把同一批地址写进 `backend/sql/seed/orders_and_dessert.sql`（保持"新库 = 基线"）。若还有其他已有库要升级，再按 `backend/sql/README.md` 的约定新增日期化迁移，并写明回滚。
4. **切换展示**：`frontend/.env` 设 `VITE_PRODUCT_IMAGE_UNIFORM=false` 后重新构建。缺图的商品会回退到统一图；首页与登录页主视觉（`BRAND_HERO_IMAGE`）不受影响。

```sql
-- 模板：<URL_…> 必须全部换成第 1 步返回的真实地址后才能执行；按 name 匹配，只改 image 列
UPDATE dessert SET image = '<URL_strawberry_mousse_cake>' WHERE name = '草莓慕斯蛋糕';
UPDATE dessert SET image = '<URL_tiramisu>'               WHERE name = '提拉米苏';
UPDATE dessert SET image = '<URL_chocolate_lava_cake>'    WHERE name = '巧克力熔岩蛋糕';
UPDATE dessert SET image = '<URL_mango_crepe_cake>'       WHERE name = '芒果千层蛋糕';
UPDATE dessert SET image = '<URL_red_velvet_cake>'        WHERE name = '红丝绒蛋糕';
UPDATE dessert SET image = '<URL_croissant>'              WHERE name = '法式可颂';
UPDATE dessert SET image = '<URL_whole_wheat_toast>'      WHERE name = '全麦吐司';
UPDATE dessert SET image = '<URL_meat_floss_bread>'       WHERE name = '肉松面包';
UPDATE dessert SET image = '<URL_dirty_bread>'            WHERE name = '脏脏包';
UPDATE dessert SET image = '<URL_matcha_latte>'           WHERE name = '抹茶拿铁';
UPDATE dessert SET image = '<URL_orange_juice>'           WHERE name = '鲜榨橙汁';
UPDATE dessert SET image = '<URL_americano_coffee>'       WHERE name = '美式咖啡';
UPDATE dessert SET image = '<URL_blueberry_cheesecake>'   WHERE name = '蓝莓芝士蛋糕';
UPDATE dessert SET image = '<URL_souffle>'                WHERE name = '舒芙蕾';
UPDATE dessert SET image = '<URL_caramel_pudding>'        WHERE name = '焦糖布丁';
UPDATE dessert SET image = '<URL_vanilla_icecream>'       WHERE name = '香草冰淇淋';
UPDATE dessert SET image = '<URL_matcha_icecream>'        WHERE name = '抹茶冰淇淋';
-- 核对：应返回 17 行、17 个不同地址
SELECT name, image FROM dessert ORDER BY id;

-- 回滚：恢复统一图（只影响这 17 款）
-- UPDATE dessert SET image = 'https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/2026/10/5f6bcc06-e40d-46af-9200-78a8c143e842.png'
--  WHERE name IN ('草莓慕斯蛋糕','提拉米苏','巧克力熔岩蛋糕','芒果千层蛋糕','红丝绒蛋糕','法式可颂','全麦吐司','肉松面包','脏脏包',
--                 '抹茶拿铁','鲜榨橙汁','美式咖啡','蓝莓芝士蛋糕','舒芙蕾','焦糖布丁','香草冰淇淋','抹茶冰淇淋');
```
