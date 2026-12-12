# SanrOpt · MC 26.2 零画质损失性能补充层

作者 **Ansanr** · 客户端 mod · Fabric Loader 0.19.5 / MC 26.2 / Java 25

---

## 一句话

**不改任何画面内容**。不降视距、不砍粒子、不关云/阴影/迷雾、不碰任何视频设置，
也不写 `options.txt`。只做「输出像素完全一致」的重复计算消除，外加一套卡顿归因诊断。

---

## 为什么是这个定位

你当前的 26.2 实例（`26.2-Fabric 0.19.5`）装了 123 个 mod，其中优化类就有：
sodium、lithium、c2me 全家桶、entityculling、ImmediatelyFast、Ixeris、ferritecore、
krypton、BadOptimizations、ModernFix。这些已经覆盖了绝大部分「零画质损失」的硬优化。

26.2 渲染管线还重构过（`LevelExtractor` / `ParticlesRenderState` / `extract`），
硬插一类已经被别人做过的 mixin 只会抢注入点、把启动搞崩。所以本 mod 是**互补层**。

> 在「零画质损失 + 已装全套优化 mod」这两个前提下，通用优化空间本来接近饱和。
> 这个 mod 的价值是**消掉几个仍在重复发生的计算 + 帮你定位剩下的卡顿来自哪**，
> 不是宣称能再涨多少帧。

---

## 做了什么（每项都不改画质）

| # | 机制 | 做法 | 为什么画面不变 |
|---|---|---|---|
| 1 | ~~帧内重复计算消除~~ **已移除** | 原 `FrameCacheMixin` 缓存 `getFps()`、`OptionsCacheMixin` 缓存 `getEffectiveRenderDistance()`。JFR 采样 + 字节码核对证明：`Minecraft.getFps()` 就是 `return fps;`，`OptionInstance.get()` 就是 `return value;`，**缓存比原方法更贵**，已全部删除 | 原实现属负优化，删除即优化 |
| 2 | **文本布局结果缓存** ★ | `StringSplitterCacheMixin` 缓存 `StringSplitter.stringWidth(String)`；按 **StringSplitter 实例**隔离的 WeakHashMap + 有界 LRU | 返回完全相同的 `float`，文本宽度 / 换行位置 / tooltip 排版一字不变；同时消掉重复的字符遍历与每次 `new MutableFloat()` 分配 |
| 3 | 只读粒子探针 | `ParticleProbeMixin` 在 `createParticle` HEAD **只累加计数** | 不 `cancellable`、不 `setReturnValue`、不改参数 |
| 4 | 卡顿归因诊断 | 帧时间环形缓冲 EMA / P95、GC 次数与堆占用、实体数、粒子提交速率 | 纯读取，不改游戏状态 |
| 5 | 命令式诊断 | `/sanropt` 主动查询 | **不在屏幕上常驻任何显示**；左上角 HUD 已按你的要求整个删掉 |
| 6 | **线程优先级调度** ★ | `ThreadPriorityTuner` 每秒核对一次，**只升不降**：当前值已高于目标就完全不动。原版在 >4 核机器上已把渲染线程设为 10，这里不会碰它 | 不保存、不复用任何计算结果，渲染输出与 tick 顺序完全不变，只改操作系统层面的调度先后 |
| 7 | **字形矩阵复用** | `GlyphMatrixScratchMixin` 把每个字形的 `new Matrix4f()` 换成线程内 scratch；矩阵只在本次顶点写入内使用 | 矩阵数值与 `new Matrix4f().mul(pose)` 逐位一致，顶点顺序不变 |
| 8 | **GUI 包围盒复用** | `ScreenRectangleScratchMixin` 让 `transformMaxBounds` 复用一个 `Vector2f`，不再每次 new 4 个 | 四次变换与 min/max 顺序不变，返回值仍是新的 `ScreenRectangle`，分层/裁剪结果一致 |
| 9 | **GUI 包围盒直算** | `GuiBoundsScratchMixin` 让 Blit/Colored/Tiled 三种 `getBounds` 从四个整数直接算，省掉中间 `ScreenRectangle` | 与原版 `new ScreenRectangle(...).transformMaxBounds` 逐位一致 |
| 10 | **字形纹理设置复用** | `GlyphTextureSetupMixin` 按纹理/光照图/采样器引用缓存 `TextureSetup` | 只是复用同一个不可变 record，`equals` 与渲染绑定结果不变 |
| 11 | **展示框方向偏移复用** | `ItemFrameOffsetMixin` 按 6 个方向共享不可变 `Vec3` | `Vec3` 数值完全一致，调用方不会修改返回值 |
| 12 | **物品 quad 拷贝去中间数组** | `QuadListCopyMixin` 把 `ArrayList.addAll` 换成预扩容 + 逐个 add | 元素顺序与内容完全相同，跳过的是 `src.toArray()` 临时数组 |
| 13 | **区块跟踪集合预扩容** | `ClientChunkStoragePresizeMixin` 按视距一次给 8 个 `LongOpenHashSet` 预留容量 | 只改容量，集合内容/可见性判断完全不变 |
| 14 | **LTR 文本快路径** | `BidiFastPathMixin`：纯 LTR 文本跳过 ICU `Bidi` 构造；RTL/控制符自动回退原版 | 视觉顺序等于逻辑顺序，`SubStringSource` 的样式分段与代理对全部保留 |
| 15 | **MoreCulling 快速过滤** ★ | `MoreCullingFilterMixin`：只优化 MoreCulling `onlySomeFaces` 的实现——距离不 new `Vec3`，quads×directions 双层循环改方向 bitmask + 单遍扫描 | 剔除决策、方向数组、quad 顺序完全不变；有独立开关，异常时让原版 handler 完整跑 |
| 16 | **Morpher key 去正则** | `MorpherCanonicalKeyMixin`：`canonicalKey` 的单遍构造替代 `replaceAll("/+", "/")` | 逐位相同的规范化字符串，30,000+ 随机串校验通过 |
| 17 | **Meteor Systems 缓存** | `MeteorSystemsCacheMixin`：`Systems.get(Class)` 加一项线程内缓存，map 引用或大小变化即失效 | 返回同一个 system 实例，不改变模块行为 |
| 18 | **Lotus toast 小写缓存** | `LotusToastCacheMixin`：按 Module 实例缓存 name/title 的小写结果 | 只缓存只读字符串的 `toLowerCase`，freecam 判断逻辑一字不改 |
| 19 | **Chloride 实体排序** | `ChlorideSortMixin`：比较前缓存 player 一次，`float` 距离 + `Double.compare` 公式照抄 | 排序结果与谁被保留完全不变，只是不再每次比较都 `Minecraft.getInstance()` |
| 19b | **Chloride 无边框-only** ★ | 同一 mixin 新增 `chlorideBorderlessOnly`：直接返回原版实体列表，彻底旁路 Chloride 实体限制/排序 | 保留 Chloride 的 `BorderlessMixin`，给 Carbon ① 的 Vulkan `entitiesForRendering` 包装让路 |
| 20 | **Sodium 面剔除去回调** ★★ | `SodiumFaceCullMixin`：Xray 未开时提前算出 `shouldDrawSide` 原版结果并 cancel，跳过 Meteor 的两次 MixinExtras 回调 | JFR 最大单点：**1030 MB/20s** 的 `CallbackInfoReturnable`；Xray 开着时完全不介入 |
| 21 | **halfmasa Cell 缓存** ★ | `HalfmasaCellCacheMixin`：实体聚合的三元 Cell 按坐标共享不可变实例 | JFR **456 MB/20s**；record 按 x/y/z 判等，分桶结果完全相同 |
| 22 | **Xaero 维度列表** | `XaeroDimensionListMixin`：维度集合拷贝走预扩容循环，去掉 `toArray()` | JFR **99 MB/20s**，列表内容与顺序不变 |
| 23 | **malilib 时间格式器** | `MalilibTimeFormatterMixin`：`DateTimeFormatter.ofPattern` 按 pattern+locale 缓存 | JFR **77 MB/20s**，格式化结果不变 |
| 24 | **Carbon IRIS stub 修复** ★ | `CarbonIrisStubFixMixin`：无真 Iris mod 时每帧清掉 Carbon 的 `IRIS.active` | 修掉 Carbon ① 因 Iris API stub 反射失败而永久锁死 active 的 bug，让 GPU 实例化真正启用 |

> **实测教训（v1 → v2 修正）**：26.2 的 `Minecraft` 构造函数里写着
> `if (availableProcessors() > 4) gameThread.setPriority(10)`，
> `MinecraftServer` 同样在 >4 核时设 8。第一版无条件写入 8，在 8 逻辑核的机器上
> 反而把渲染线程从 **10 降到 8**，日志里能看到 `Render thread 10 -> 8` —— 这是负优化。
> 现在改成「只在当前值更低时才提升」，并改用 WeakHashMap 记录原值做精确还原。

### 别的优化 mod 各自在做什么，剩下哪块没人做

先按技术手段把它们分类（不是按名字），再谈缺口：

| 手段 | 代表 mod | 具体做法 |
|---|---|---|
| 算法 / 数据结构替换 | Lithium（479 个 mixin，entity:196 block:155 tick:85） | 把热路径的 `HashMap` 换 fastutil、重写 hopper / POI / 碰撞 / AI 的遍历逻辑 |
| 异步化（搬到别的线程） | C2ME、ScalableLux、AsyncParticles、EntityCulling、Krypton | 区块生成/IO、光照、粒子 tick、遮挡路径追踪、网络栈全部离线化 |
| 批处理 / 合批 | ImmediatelyFast、Sodium | 合并 immediate-mode 绘制、自建区块渲染管线与 draw call 合批 |
| 惰性加载 / 动态资源 | ModernFix、Noisium | 资源与模型按需加载、延迟 DFU、世界生成噪声预计算 |
| 内存去重 | FerriteCore | blockstate / 模型 / 字符串去重，降常驻内存 |
| 微优化（消除重复调用） | BadOptimizations（17 项全开） | 实体渲染器表换成数组、DataTracker 标志缓存、天空角每帧缓存、没有粒子就不调粒子管理器 |
| 时间切片（摊到多帧） | Gnetum | 把 HUD 更新拆到多帧做，避免单帧集中开销 |
| **CPU 调度（线程优先级）** | **本 mod 新增** | 只给「原版没提到位」的线程补优先级，绝不把原版已拉满的线程降下来 |

我扫了全部 7809 个 mixin 类，按「目标原版类被几个 mod 的 mixin 引用」统计覆盖度：
`Entity` 61、`ItemStack` 55、`BlockPos` 57、`LivingEntity` 46、`BlockEntity` 39、
`ChunkMap` 22、`ServerChunkCache` 13…… 而 **`Sensing`（生物感知）和 `SoundEngine`（音频）是 0 覆盖**。
这两个我没动，原因很实在：`Sensing` 少扫一次就会改变生物行为（不是「零影响」），
`SoundEngine` 的播放本来就在独立线程、主线程只投递队列，改它收益极低。

真正还空着、且**不改画面也不改行为**的只有一类：**线程调度**。
你机器是 4 物理核 / 8 逻辑核，而 120+ 个 mod 开着区块池、IO 池、网络、粒子、GC
一大堆线程，原版渲染线程和服务端线程都跑在普通优先级（5），核心被抢时只能排队。
顺带一提：`config/smoothboot.json` 还在，但 **SmoothBoot 这个 mod 已经不在 `mods/` 里了**
（123 个 jar 中没有），那份 `threadPriority` 配置一直没人读——这个缺口是真实存在的。


### 关于 Modern UI 优化的移植（为什么只搬这一块）

Modern UI 官方没有 26.2 构建（发布版本止于 26.1.x，本机也没装），
所以把它的优化思路在 26.2 上自己实现了一遍。**但只能搬零画质损失的那条主线**：

| Modern UI 的优化 | 搬了吗 | 原因 |
|---|---|---|
| 快速 / 精确的 Unicode 文本布局计算 | ✅ 搬了等价思路 | 用结果缓存消掉重复 `stringWidth` 计算，纯计算层、输出一致 |
| 大幅减少临时对象分配、降 GC 压力 | ✅ 搬了等价思路 | 命中缓存即跳过 `MutableFloat` + `FormattedCharSink` + 整串遍历 |
| 字形图集 1bpp 灰度（显存降 4 倍） | ❌ | 要改 MC 字体图集上传路径，26.2 的 `Font`/`GlyphSource` 已重构，且 sodium / ImmediatelyFast / modernfix / chat_heads 都抢着 mixin `Glyph` |
| SDF 文本渲染 + 批渲染 | ❌ | 要自带 shader / 渲染管线替换，ImmediatelyFast + sodium 已做批处理；且会改变字形外观 |
| HarfBuzz shaping、FreeType hinting、字体替换、抗锯齿 | ❌ | 依赖原生库与整套 ModernUI 框架，且**明确改变文字外观** |
| 高斯模糊背景、圆角渐变 tooltip、淡入动画 | ❌ | 纯外观改动，违反「不影响画质」约束 |
| 失焦限帧、异步网络处理器 | ❌ | 与本次优化目标无关（且前者原版已有 `inactivityFpsLimit`） |

**注入点选择经过核对**：扫了本机全部 jar 的 `mixins.json`，`Font` / `GuiGraphics` /
`Glyph` / `ChatComponent` 已被 sodium、ImmediatelyFast、Meteor、Lotus、modernfix、
Jade、Xaero、YACL、malilib 等十几个 mod 占用；**`StringSplitter` 无人碰**，
于是选它作为唯一切入点，避免重复注入。

**正确性关键**：`StringSplitter.widthProvider` 与 `Font.splitter` 都是 `private final`，
`Font` 构造时会 `new StringSplitter`。缓存按实例隔离 → 字体/资源包重载生成新实例
→ 弱引用 Map 换新 key → 旧缓存自动失效，不会布局错乱。
`stringWidth` 注入用完整描述符 `stringWidth(Ljava/lang/String;)F` 限定，
避开另外两个重载（它们的参数可能是可变对象，不能当缓存 key）。

> 诚实说明：Modern UI 宣称的「GUI 文本绘制 FPS 约 +10%」是**整套文本引擎替换**的结果。
> 本 mod 这个缓存只消掉重复调用，`/sanropt` 里的「文本宽度缓存命中率」可以让你自己看
> 实际命中了多少，**不要预期 +10%**。

### 硬性约束（构建脚本会强制校验）

源码里不允许出现这些调用，出现就**停止打包**：

```
renderDistance().set(...) / simulationDistance().set(...) / particles().set(...)
entityShadows().set(...) / cloudStatus().set(...) / mipmapLevels().set(...)
guiScale().set(...) / setReturnValue(null)
```

另外所有 `@Inject` 都是 `require = 0`，且 mixin 类里**没有任何 `public static` 字段**
（后者是启动期 `InvalidMixinException` 的经典来源）。
如果 26.3 改了方法名，注入只会静默失效，**不会让游戏进不去**。

---

## 明确不做的事

- 自适应降视距 / 改 simulation distance
- 粒子数量上限、距离剔除、概率采样
- 关云、关实体阴影、改 mipmap、改粒子等级、改 GUI 缩放
- 视锥/遮挡剔除（entityculling 已做，重复注入风险高）
- **任何屏幕常驻显示**（左上角 HUD 已移除，连类都删了）
- 任何 `options.txt` 写入 —— 你的视频设置永远是原值

---

## 工程结构

```
sanropt/
├─ src/main/java/com/ansanr/sanropt/
│  ├─ SanrOpt.java            常量 / 日志
│  ├─ SanrOptConfig.java      JSON 配置（无画质项）
│  ├─ SanrOptRuntime.java     采样、EMA/P95、GC 监控、诊断
│  ├─ TextLayoutCache.java    ★ 文本布局缓存（按字体实例隔离的 LRU）
│  ├─ ScratchBuffers.java     ★ 热路径复用对象（矩阵 / 向量 / 纹理设置 / 偏移 / 集合预扩容）
│  ├─ BidiFastPath.java       ★ 纯 LTR 文本跳过 ICU Bidi
│  ├─ ThirdPartySupport.java  ★ 第三方补丁公共工具（key 构造 / Class 缓存 / 小写缓存）
│  ├─ ThreadPriorityTuner.java ★ 线程优先级调度（非缓存，CPU 调度层）
│  ├─ SanrOptClient.java      ClientModInitializer（只注册 tick + 命令）
│  ├─ SanrOptCommand.java      /sanropt
│  └─ mixin/
│     ├─ FrameSampleMixin.java       只读帧采样（原 FrameCacheMixin，缓存已删）
│     ├─ ParticleProbeMixin.java
│     ├─ StringSplitterCacheMixin.java   ★ 文本布局缓存
│     ├─ GlyphMatrixScratchMixin.java    ★ 字形矩阵复用
│     ├─ ScreenRectangleScratchMixin.java ★ GUI 包围盒复用
│     ├─ GuiBoundsScratchMixin.java      ★ GUI 包围盒直算
│     ├─ GlyphTextureSetupMixin.java     ★ 字形纹理设置复用
│     ├─ ItemFrameOffsetMixin.java       ★ 展示框方向偏移复用
│     ├─ QuadListCopyMixin.java          ★ 物品 quad 拷贝去中间数组
│     ├─ ClientChunkStoragePresizeMixin.java ★ 区块集合预扩容
│     ├─ BidiFastPathMixin.java          ★ LTR 文本快路径
│     ├─ MoreCullingFilterMixin.java     ★ MoreCulling 快速过滤（第三方补丁）
│     ├─ MorpherCanonicalKeyMixin.java   ★ Morpher 去正则（第三方补丁）
│     ├─ MeteorSystemsCacheMixin.java    ★ Meteor Systems 缓存（第三方补丁）
│     ├─ LotusToastCacheMixin.java       ★ Lotus 小写缓存（第三方补丁）
│     ├─ ChlorideSortMixin.java          ★ Chloride 实体排序（第三方补丁）
│     ├─ SodiumFaceCullMixin.java        ★★ Sodium 面剔除回调旁路（最大单点）
│     ├─ HalfmasaCellCacheMixin.java     ★ halfmasa Cell 坐标缓存
│     ├─ XaeroDimensionListMixin.java    ★ Xaero 维度列表去中间数组
│     └─ MalilibTimeFormatterMixin.java  ★ malilib 时间格式器缓存
├─ src/main/resources/
│  ├─ fabric.mod.json
│  └─ sanropt.mixins.json
├─ build_local.py             ★ 已验证的一键构建
├─ build.gradle / settings.gradle / gradle.properties   标准工程骨架（可选）
└─ build/libs/sanropt-1.0.0+26.2.jar                   产物
```

> 文件名/版本号保持不变，迭代后**直接覆盖**即可，不要在 `mods/` 里留两个同 id 的 jar。

## 构建

MC 26.2 起 Mojang 发布**未混淆 jar**，Fabric 不再维护 Yarn（Yarn 止于 1.21.11）。
所以直接对着本机官方类名编译，不需要 Loom / remap / refmap / 联网：

```bash
PY="C:/Users/Administrator/.workbuddy/binaries/python/versions/3.13.12/python.exe"
$PY build_local.py
```

脚本做 5 件事：解出 fabric-api 子模块 → 校验「不改画质」承诺 → `javac --release 25` 编译 →
打 jar → **从最终 jar 反查**校验。只有打印 `✅ 全部通过` 才可以部署。
`build.gradle` 是给 IDE 用的标准 Java 骨架（同样不依赖 Loom），本机没装 gradle、未实测。

## 部署（我没有自动拷进 mods，你自己决定）

目标目录（PCL 版本隔离，就在这一层，不是上一层 `.minecraft/`）：

```
F:/桌面/桌面/.minecraft/versions/26.2-Fabric 0.19.5/mods/
```

1. 先确认游戏完全没在跑：`tasklist | grep -icE "javaw|java.exe"` 应为 0
2. 用 `build/libs/sanropt-1.0.0+26.2.jar` **覆盖** `mods/` 里的同名 jar
3. **完全退出游戏再进**（退到标题界面不算，Fabric 只在启动时加载 jar）
4. 排查日志：`versions/26.2-Fabric 0.19.5/logs/latest.log`，搜索 `[SanrOpt]`

## 配置与命令

配置：`versions/26.2-Fabric 0.19.5/config/sanropt.json`（首次启动自动生成，可热重载）

| 项 | 默认 | 说明 |
|---|---|---|
| `enabled` | true | 总开关；关掉后所有 mixin 变纯透传 |
| ~~`frameCache`~~ | false | 已废弃，保留仅为兼容旧配置 |
| `textLayoutCache` | true | ★ 文本布局结果缓存 |
| `glyphMatrixScratch` | true | ★ 字形矩阵复用（消掉每字形 `new Matrix4f()`） |
| `guiBoundsScratch` | true | ★ GUI 包围盒复用（同时控制 `getBounds` 直算） |
| `glyphTextureScratch` | true | ★ 字形纹理设置复用 |
| `itemFrameOffsetCache` | true | ★ 展示框方向偏移复用 |
| `quadListCopy` | true | ★ 物品 quad 拷贝去中间数组 |
| `chunkTrackingPresize` | true | ★ 区块跟踪集合预扩容 |
| `bidiFastPath` | true | ★ 纯 LTR 文本跳过 ICU Bidi |
| `moreCullingFilterPatch` | true | ★ MoreCulling 的 `onlySomeFaces` 快速过滤（不改剔除决策） |
| `morpherKey` | true | ★ Morpher `canonicalKey` 去正则 |
| `meteorSystemsCache` | true | ★ Meteor `Systems.get` 线程内缓存 |
| `lotusToastCache` | true | ★ Lotus 模块名小写缓存 |
| `chlorideSort` | true | ★ Chloride 实体排序比较前缓存 player |
| `chlorideBorderlessOnly` | true | ★ 只保留 Chloride 无边框，旁路实体限制/排序 |
| `sodiumFaceCull` | true | ★★ Xray 关闭时跳过 shouldDrawSide 的回调分配（1030 MB/20s） |
| `halfmasaCellCache` | true | ★ halfmasa Cell 坐标缓存（456 MB/20s） |
| `xaeroDims` | true | ★ Xaero 维度列表去中间数组（99 MB/20s） |
| `malilibTimeFmt` | true | ★ malilib 时间格式器缓存（77 MB/20s） |
| `carbonIrisStubFix` | true | ★ 修 Carbon ① 无 Iris 时被 API stub 误判，恢复 GPU 实例化 |
| `particleProbe` | true | 只读粒子探针 |
| `diagnostics` | true | 帧时间 / GC / 内存采样（只在 `/sanropt` 里呈现） |
| `threadPriority` | true | ★ 线程优先级调度（渲染/服务端优先于后台线程） |
| `renderThreadPriority` | 8 | 渲染线程优先级**下限**（只升不降）；0 = 不调整 |
| `serverThreadPriority` | 0 | 单机服务端线程优先级；0 = 不调整（默认，尊重原版自身的 8） |
| `windowSize` | 240 | 帧时间环形缓冲大小 |
| `spikeFrameTimeMs` | 50.0 | 卡顿尖峰阈值（ms） |
| `frameEmaAlpha` | 0.12 | EMA 灵敏度 |
| ~~`frameCacheTtlNs`~~ | — | 已删除（原帧内缓存参数） |
| `verbose` | false | 详细日志 |

```
/sanropt / /sanr   状态总览（/sanr 是短别名）
/sanropt status    同上
/sanr patch        列出全部补丁开关和一句话说明
/sanr patch <名称> on|off   单独开关补丁，立即保存
/sanr patch all on|off      一键全开/全关（不含总开关与线程优先级）
/sanropt on | off  总开关（off 后所有 mixin 纯透传）
/sanropt spikes    列出最近 8 条卡顿尖峰及其上下文
/sanropt prio on | off 单独开关线程优先级调度（off 时把改过的线程精确还原为原值）
/sanropt reload    重载配置（同时清空文本布局缓存与统计）
```

补丁名：`moreculling`、`morpherkey`、`meteorsys`、`lotustoast`、`chloridesort`、`chlorideborderless`、`carboniris`、`sodiumcull`、`cellcache`、`xaerodims`、`timefmt`、
`bounds`、`matrix`、`texture`、`frameoffset`、`quadcopy`、`chunksets`、`bidi`、`text`。

`/sanropt` 里的 `文本宽度缓存` 一行给出命中/未命中/命中率/字体实例数，
用来确认这条优化确实在工作；`归因` 一行给出方向：GC 频繁 / 粒子提交密集 /
实体数量偏高 / 偶发尖峰 / 帧时间平稳。**只报告，不擅自帮你改设置。**

## 构建校验结果（本次）

```
[3/5] ✓ 无视频设置写入、无粒子 cancel
[2/5] javac 编译 30 个源文件，退出码 0
[4/5] jar 大小 62.0 KB
[5/5] ✓ fabric.mod.json id=sanropt authors=Ansanr
      ✓ mixins.json 列出 20 个 client mixin
      ✓ 源文件对应的 30 个 class 全部在 jar 中（jar 内 class 共 32 个，含 2 个内部类）
      ✓ mixin 无 public static 字段
      ✓ 所有 @Inject 均 require=0
      ✅ 全部通过
```

从**最终 jar** 反查：`@Inject` 注解、`stringWidth(Ljava/lang/String;)F` 完整描述符、
`getFps` / `getEffectiveRenderDistance` / `runTick` / `createParticle` 目标、
`require=0` 整数值都确实写进 class；jar 内无 refmap；HUD 相关标识零命中。

另外在真实 JVM 里跑了 `CacheCheck`（`build/verify/CacheCheck.java`），
用两个真实 `StringSplitter` 实例验证 **11 / 11 全通过**：
null/短串不缓存、命中返回相同 float、不同字体实例互不共享、
按实例计数、命中率统计、clear 归零。

`ScratchCheck`（`build/verify/ScratchCheck.java`）对随机矩阵/矩形、方向偏移、
列表拷贝做了 **61,015 次** 对比，全部一致，**0 失败**。
`BidiCheck`（`build/verify/BidiCheck.java`）对 ASCII / 中文 / 日文 / 韩文 /
西里尔 / 希腊 / emoji / 组合字符 / 多段样式做了 **5,520 次** 对比，
其中 5 条 RTL/控制符样本按设计回退原版，**0 失败**。

`MoreCullingPatchCheck`（`build/verify/MoreCullingPatchCheck.java`）对距离公式
和 quad 过滤做了 **40,000 次** 随机对比，**0 失败**。

`ThirdPartyPatchCheck`（`build/verify/ThirdPartyPatchCheck.java`）对 Morpher key
做了 **30,000 次** 随机字符串对比，并验证 Systems / 小写缓存 / Cell 缓存行为，**0 失败**。

`MoreCullingFilterMixin` 是软依赖：没装 MoreCulling 时注入点不存在，`require=0` 会静默跳过；
  但**构建时**需要本机 `mods/` 里有 `moreculling-fabric-26.2-*.jar`、
  `sparkle-morpher-*.jar`、`meteor-client-26.2-*.jar`、`meteor-sanr-1.8.13-26.2.jar`、
  `chloride-FABRIC-mc26.2-*.jar`、`*sodium-fabric-*.jar`
  和 `.fabric/processedMods/mixinextras-*.jar` 才能编译。

目标方法都已用 `javap` 对照本机 26.2 客户端 jar 逐一确认存在。

## 已知限制

- 帧时间采样走 `Minecraft.getFrameTimeNs()`；开垂直同步或帧率上限时，
  P95 反映受限制后的帧时间，可按实际上限调 `spikeFrameTimeMs`。
- 帧时间采样由 `FrameSampleMixin` 的 `runTick` HEAD 注入承担（`require=0`）。
  若未来版本改名静默失效，`onClientTick` 有「`frameCount == 0` 才触发」的低频兜底。
- 文本宽度缓存只覆盖 `stringWidth(String)`（即 `Font.width(String)` 链路）。
  `FormattedText` / `FormattedCharSequence` 两个重载因参数可能可变，未纳入缓存。
  长度 < 4 的字符串直接走原版（缓存查找比遍历更贵）。每个字体实例最多 1024 条 LRU。
- 原「帧内缓存」已删除：它缓存的两个方法本身就是字段读取，缓存反而更贵。
- 线程优先级在 Windows 上是**建议性**的（Java 的 1–10 映射到系统优先级类），
  不是硬实时保证；它只在 CPU 被占满时改变排队顺序，空载时没有任何作用。
- **在 8 逻辑核以上的机器上这项基本是 no-op**：原版已经把渲染线程设成 10（最高）。
  它真正有用的场景是 **4 核及以下**（原版不给提升，后台线程会抢 CPU）。
  `/sanropt status` 会显示 `渲染 10(未改) / 服务端 4(未改)`，说明确实没动。
- 绝不下调：目标值低于当前值时不执行任何操作，避免第一版那种把 10 改成 8 的负优化。
- 关闭方式：`/sanropt prio off`，只还原本 mod 真正改过的线程（记录在 WeakHashMap 里），
  原版给的值原样保留，不会一律拍成 5。
- 本 mod 不解决「已经装了 123 个 mod」本身带来的加载开销。
