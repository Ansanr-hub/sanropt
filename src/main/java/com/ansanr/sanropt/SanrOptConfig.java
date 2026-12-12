package com.ansanr.sanropt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 配置。全部是「不改动画面内容」的开关：
 * 这里没有任何视距 / 粒子数量 / 云 / 阴影 / mipmap 之类的项，
 * 因为那些都会改变渲染输出，本 mod 明确不做。
 */
public final class SanrOptConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile Path path;

    /** 总开关。关闭后所有 mixin 立即变为纯透传。 */
    public boolean enabled = true;
    /**
     * 已废弃：原「帧内重复计算缓存」（getFps / getEffectiveRenderDistance）。
     * JFR 采样 + 字节码核对证明原版这两个方法本身就是字段读取，缓存反而更贵，已删除。
     * 字段保留只为兼容旧配置文件，不再有任何作用。
     */
    @Deprecated
    public boolean frameCache = false;
    /** 文本布局结果缓存：消掉重复的 stringWidth 计算与 MutableFloat 分配。 */
    public boolean textLayoutCache = true;
    /** 字形矩阵复用：每个字形不再 new Matrix4f，改用线程内 scratch。 */
    public boolean glyphMatrixScratch = true;
    /** GUI 包围盒复用：transformMaxBounds 不再 new 4 个 Vector2f。 */
    public boolean guiBoundsScratch = true;
    /** 字形纹理设置复用：同一组纹理/采样器引用不再每次新建 TextureSetup。 */
    public boolean glyphTextureScratch = true;
    /** 物品展示框方向偏移复用：按方向共享不可变 Vec3。 */
    public boolean itemFrameOffsetCache = true;
    /** 物品模型 quad 拷贝：跳过 ArrayList.addAll 的中间 toArray。 */
    public boolean quadListCopy = true;
    /** 区块跟踪集合按视距预扩容，减少首次加载的 rehash。 */
    public boolean chunkTrackingPresize = true;
    /** 纯 LTR 文本跳过 ICU Bidi 构造。 */
    public boolean bidiFastPath = true;
    /** 合成台结果格：复用上一次匹配的配方，跳过配方表全量扫描（FastWorkbench 同款思路）。 */
    public boolean fastCraftingResult = true;
    /** 熔炉：缓存命中/未命中的冶炼配方，避免每 tick 重扫配方表（FastFurnace 同款思路）。 */
    public boolean fastFurnaceRecipe = true;
    /** 配方倒排索引：按输入物品取候选，避免遍历该类型全部配方（FastSuite 同款思路）。 */
    public boolean fastRecipeIndex = true;
    /** F3 调试渲染器空闲时跳过：省掉每帧一次的 createDebugValueAccess 匿名对象分配。 */
    public boolean fastDebugRendererSkip = true;
    /** FOV 效果缩放为 0 时直接短路，跳过修饰符计算。 */
    public boolean fastFovShortCircuit = true;
    /** MoreCulling onlySomeFaces 的去 Vec3/位掩码快速过滤（只优化实现，不改剔除决策）。 */
    public boolean moreCullingFilterPatch = true;
    /** Morpher canonicalKey 去正则，单遍构造。 */
    public boolean morpherKey = true;
    /** Morpher setModelId 同 id 且已加载时跳过刷新（避免假人每 tick 把动画重置回第 0 帧）。 */
    public boolean morpherModelDedup = true;
    /** Morpher awaitAsyncResult 改为非阻塞轮询：任务未完成时不等待，避免主线程持锁死等。 */
    public boolean morpherAwaitNonBlocking = true;
    /**
     * Morpher 后台线程禁止调用 PeerMotionSync 的同步方法。
     * PeerMotionSync.controller 等方法带 synchronized 类锁，后台动画线程一旦调用就会与
     * 主线程持有的类锁形成锁环（主线程等 AnimationProcessor 实例锁）。
     * 拦截点放在调用方 ClientMotionSources（非同步），才能真正在拿锁之前退出。
     */
    public boolean morpherMotionGuard = true;
    /** Meteor Systems.get 的 Class 线程内缓存。 */
    public boolean meteorSystemsCache = true;
    /** Lotus StatusToast 模块名小写缓存。 */
    public boolean lotusToastCache = true;
    /** Chloride 实体数量限制排序：比较前缓存 player，比较公式不变。 */
    public boolean chlorideSort = true;
    /** 只保留 Chloride 的无边框，完全旁路它的实体提取限制（给 Carbon Vulkan 让路）。 */
    public boolean chlorideBorderlessOnly = true;
    /** Xray 未开启时旁路 Sodium shouldDrawSide 上的 MixinExtras 回调分配。 */
    public boolean sodiumFaceCull = true;
    /** halfmasa 实体聚合的 Cell 三元坐标按值缓存。 */
    public boolean halfmasaCellCache = true;
    /** 内置无边框窗口模式，替代 Chloride 的 BorderlessMixin。 */
    public boolean borderless = true;
    /** WINDOWED / BORDERLESS / FULLSCREEN / EXCLUSIVE_FULLSCREEN */
    public String borderlessMode = "BORDERLESS";
    /** F11 循环方式：ATTACH / REPLACE / OFF */
    public String borderlessF11Mode = "ATTACH";
    /** 无边框高度 +1，绕开驱动的独占全屏优化。 */
    public boolean borderlessHeightFix = true;
    /** Xaero 维度集合拷贝去 toArray 中间数组。 */
    public boolean xaeroDims = true;
    /** 修复 Carbon ① 在没有真 Iris 时被 Iris API stub 误判为光影开启。 */
    public boolean carbonIrisStubFix = true;
    /** malilib TimeFmtRegular 的 DateTimeFormatter 按 pattern+locale 缓存。 */
    public boolean malilibTimeFmt = true;
    /** 只读粒子生成速率探针（不改变任何粒子行为）。 */
    public boolean particleProbe = true;

    // ---- 原版 Bug 修复（默认开启；关掉即恢复原版行为）----
    /** MC-256850：移动活塞被当作完整碰撞方块，导致相邻面被剔除而闪烁。 */
    public boolean fixMovingPistonFlicker = true;
    /** MC-259812：文本背景管道按深度写入，导致其后实体不可见。 */
    public boolean fixTextBackgroundDepth = true;
    /** 乘客被传送时载具未同步，产生抖动。 */
    public boolean fixVehicleTeleportJitter = true;
    /** MC-263293：重生后不再重置疾跑 / 潜行切换状态。 */
    public boolean fixRespawnResetToggleKeys = true;
    /** 诊断采样（帧时间 / GC / 内存）。只在 /sanropt 里呈现，不占用屏幕。 */
    public boolean diagnostics = true;
    /**
     * 关闭模组自带的更新检查（ModMenu / Meteor 标题页 / PresenceFootsteps）。
     * 这些检查都在后台线程，不拖慢启动；关掉只是少发上百个请求、少刷日志，
     * 并避免 GitHub 不通时后台线程挂到超时。
     */
    public boolean disableUpdateChecks = false;
    /**
     * 异步日志：把控制台 / latest.log 的 appender 包进 log4j2 的 AsyncAppender，
     * 写日志只入队、落盘交给后台线程，避免某个 mod 在 tick 里刷日志时卡住主线程。
     * 注意：硬崩溃时队列里未落盘的最后几行会丢，排障期建议关掉。
     */
    public boolean asyncLogging = false;
    /**
     * 日志过滤：按 config/sanropt-logfilter.txt 里的规则丢弃噪音日志。
     * 规则为空时没有任何影响。
     */
    public boolean logFilter = true;
    /**
     * 跳过纯 IP 服务器地址的反向 DNS 查询（对标 Fast IP Ping）。
     * 只影响「192.168.x.x 这类字面 IP」的 ping 与连接握手，域名地址不受影响。
     */
    public boolean fastIpPing = true;
    /**
     * 线程优先级调度：把渲染线程与单机服务端线程提到高于普通优先级，
     * 让它们在和上百个 mod 的后台工作线程抢 CPU 时先拿到时间片。
     * 这不是缓存，也不改变任何渲染结果。
     */
    public boolean threadPriority = false;
    /** 渲染线程优先级上限：只升不降。原版在 >4 核时已设为 10，这里不会把它降下来。 */
    public int renderThreadPriority = 8;
    /** 单机服务端线程优先级；0 = 不调整（默认，尊重原版自身的 8）。 */
    public int serverThreadPriority = 0;

    /** 帧时间环形缓冲大小（帧数）。 */
    public int windowSize = 240;
    /** 判定为「卡顿尖峰」的帧时间阈值（毫秒）。 */
    public double spikeFrameTimeMs = 50.0;
    /** EMA 平滑系数，越大越灵敏。 */
    public double frameEmaAlpha = 0.12;

    public boolean verbose = false;

    public static SanrOptConfig load() {
        path = FabricLoader.getInstance().getConfigDir().resolve("sanropt.json");
        SanrOptConfig c;
        if (Files.exists(path)) {
            try {
                c = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), SanrOptConfig.class);
                if (c == null) {
                    c = new SanrOptConfig();
                }
            } catch (Exception e) {
                SanrOpt.log("配置读取失败，回退默认值: " + e.getMessage());
                c = new SanrOptConfig();
            }
        } else {
            c = new SanrOptConfig();
        }
        c.validate();
        c.save();
        return c;
    }

    /** 把用户手改的配置收敛到合法范围，避免非法值导致运行期异常。 */
    public void validate() {
        windowSize = (int) clampD(windowSize, 60, 2000);
        spikeFrameTimeMs = clampD(spikeFrameTimeMs, 5.0, 1000.0);
        frameEmaAlpha = clampD(frameEmaAlpha, 0.01, 1.0);
        renderThreadPriority = (int) clampD(renderThreadPriority, 0, 10);
        serverThreadPriority = (int) clampD(serverThreadPriority, 0, 10);
    }

    public void save() {
        Path p = path;
        if (p == null) {
            p = FabricLoader.getInstance().getConfigDir().resolve("sanropt.json");
            path = p;
        }
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            SanrOpt.LOGGER.warn("[SanrOpt] 配置写入失败: {}", e.toString());
        }
    }

    private static double clampD(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
