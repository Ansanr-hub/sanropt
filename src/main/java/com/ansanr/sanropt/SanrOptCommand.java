package com.ansanr.sanropt;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.chat.Component;

/** 纯客户端命令，只用来查看状态与开关，不修改任何游戏设置。 */
public final class SanrOptCommand {
    private SanrOptCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher,
                                CommandBuildContext context) {
        dispatcher.register(build("sanropt"));
        // 短别名，聊天栏里敲三个字母就能看补丁
        dispatcher.register(build("sanr"));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> build(String name) {
        return ClientCommands.literal(name)
                .executes(ctx -> {
                    status(ctx.getSource());
                    return 1;
                })
                .then(ClientCommands.literal("status").executes(ctx -> {
                    status(ctx.getSource());
                    return 1;
                }))
                .then(ClientCommands.literal("gui").executes(ctx -> {
                    openGui(ctx.getSource());
                    return 1;
                }))
                .then(ClientCommands.literal("on").executes(ctx -> {
                    setEnabled(ctx.getSource(), true);
                    return 1;
                }))
                .then(ClientCommands.literal("off").executes(ctx -> {
                    setEnabled(ctx.getSource(), false);
                    return 1;
                }))
                .then(ClientCommands.literal("carbon").executes(ctx -> {
                    carbonProbe(ctx.getSource());
                    return 1;
                }))
                .then(ClientCommands.literal("startup").executes(ctx -> {
                    send(ctx.getSource(), "启动耗时: " + StartupTimer.report());
                    return 1;
                }))
                .then(ClientCommands.literal("reload").executes(ctx -> {
                    SanrOptRuntime.reload();
                    send(ctx.getSource(), "配置已重载");
                    return 1;
                }))
                .then(ClientCommands.literal("prio")
                        .then(ClientCommands.literal("on").executes(ctx -> {
                            SanrOptRuntime.config().threadPriority = true;
                            SanrOptRuntime.config().save();
                            send(ctx.getSource(), "线程优先级调度已开启（渲染/服务端优先于后台线程）");
                            return 1;
                        }))
                        .then(ClientCommands.literal("off").executes(ctx -> {
                            SanrOptRuntime.config().threadPriority = false;
                            SanrOptRuntime.config().save();
                            send(ctx.getSource(), "线程优先级调度已关闭（线程已还原为普通优先级）");
                            return 1;
                        })))
                .then(buildPatchCommand())
                .then(ClientCommands.literal("logfilter")
                        .executes(ctx -> {
                            logFilterStatus(ctx.getSource());
                            return 1;
                        })
                        .then(ClientCommands.literal("reload").executes(ctx -> {
                            int n = LogFilter.reload();
                            send(ctx.getSource(), "日志过滤规则已重载：" + n + " 条生效");
                            return 1;
                        })))
                .then(ClientCommands.literal("spikes").executes(ctx -> {
                    java.util.List<String> spikes = SanrOptRuntime.spikeLines();
                    FabricClientCommandSource src = ctx.getSource();
                    if (spikes.isEmpty()) {
                        send(src, "暂无卡顿尖峰记录");
                    } else {
                        send(src, "最近卡顿尖峰（共 " + spikes.size() + " 条）：");
                        for (String line : spikes) {
                            send(src, "  " + line);
                        }
                    }
                    return 1;
                }));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> buildPatchCommand() {
        LiteralArgumentBuilder<FabricClientCommandSource> patch = ClientCommands.literal("patch")
                .executes(ctx -> {
                    patchStatus(ctx.getSource());
                    return 1;
                });

        String[] names = {
                "moreculling", "morpherkey", "meteorsys", "lotustoast", "chloridesort", "chlorideborderless", "sodiumcull", "cellcache", "xaerodims", "timefmt", "borderless", "carboniris",
                "bounds", "matrix", "texture",
                "frameoffset", "quadcopy", "chunksets", "bidi", "text", "crafting", "furnace", "recipeindex", "debugrender", "fov",
                "piston", "textdepth", "vehicleteleport", "respawnkeys"
        };
        for (String name : names) {
            patch.then(ClientCommands.literal(name)
                    .then(ClientCommands.literal("on").executes(ctx -> {
                        setPatch(ctx.getSource(), name, true);
                        return 1;
                    }))
                    .then(ClientCommands.literal("off").executes(ctx -> {
                        setPatch(ctx.getSource(), name, false);
                        return 1;
                    })));
        }
        patch.then(ClientCommands.literal("all")
                .then(ClientCommands.literal("on").executes(ctx -> {
                    setAllPatches(ctx.getSource(), true);
                    return 1;
                }))
                .then(ClientCommands.literal("off").executes(ctx -> {
                    setAllPatches(ctx.getSource(), false);
                    return 1;
                })));
        return patch;
    }

    private static void status(FabricClientCommandSource src) {
        Minecraft mc = src.getClient();
        for (String line : SanrOptRuntime.statusLines(mc)) {
            send(src, line);
        }
    }

    /**
     * 打开配置界面。
     * <p>
     * 必须用 {@code execute} 延后一拍：聊天栏在回车时先同步执行客户端命令，紧接着把当前屏幕关掉，
     * 同步打开的话刚建好的界面会被它顺手关掉。
     */
    private static void openGui(FabricClientCommandSource src) {
        Minecraft mc = src.getClient();
        mc.execute(() -> mc.setScreenAndShow(new SanrOptConfigScreen(null)));
    }

    private static void patchStatus(FabricClientCommandSource src) {
        SanrOptConfig c = SanrOptRuntime.config();
        send(src, "补丁开关（/sanr patch <名称> on|off，改完立即保存）：");
        send(src, "  moreculling " + on(c.moreCullingFilterPatch)
                + "  MoreCulling onlySomeFaces：不 new Vec3，quad 过滤改 bitmask 单遍");
        send(src, "  morpherkey  " + on(c.morpherKey)
                + "  Morpher canonicalKey：去正则，单遍构造");
        send(src, "  morpherdedup " + on(c.morpherModelDedup)
                + "  Morpher setModelId：同 id 已加载时跳过刷新");
        send(src, "  meteorsys   " + on(c.meteorSystemsCache)
                + "  Meteor Systems.get：Class 线程内缓存");
        send(src, "  lotustoast  " + on(c.lotusToastCache)
                + "  Lotus StatusToast：模块名小写缓存");
        send(src, "  chloridesort " + on(c.chlorideSort)
                + "  Chloride 实体排序：比较前缓存 player，公式不变");
        send(src, "  chlorideborderless " + on(c.chlorideBorderlessOnly)
                + "  只保留 Chloride 无边框，旁路实体限制/排序（给 Carbon Vulkan 让路）");
        send(src, "  sodiumcull  " + on(c.sodiumFaceCull)
                + "  Xray 关闭时旁路 Sodium shouldDrawSide 的 MixinExtras 回调分配");
        send(src, "  cellcache   " + on(c.halfmasaCellCache)
                + "  halfmasa 实体聚合 Cell 按坐标共享，省 27×N 次分配");
        send(src, "  xaerodims   " + on(c.xaeroDims)
                + "  Xaero 维度集合拷贝去 toArray 中间数组");
        send(src, "  timefmt     " + on(c.malilibTimeFmt)
                + "  malilib DateTimeFormatter 按 pattern+locale 缓存");
        send(src, "  borderless  " + on(c.borderless)
                + "  内置无边框窗口模式（不依赖 Chloride）");
        send(src, "  carboniris  " + on(c.carbonIrisStubFix)
                + "  修复 Carbon 无 Iris 时被 API stub 误判为光影开启");
        send(src, "  bounds      " + on(c.guiBoundsScratch)
                + "  GUI 包围盒：复用 Vector2f + 四整数直算，省掉中间 ScreenRectangle");
        send(src, "  matrix      " + on(c.glyphMatrixScratch)
                + "  字形矩阵：复用 Matrix4f，不再每字形新建");
        send(src, "  texture     " + on(c.glyphTextureScratch)
                + "  字形纹理设置：按引用复用 TextureSetup record");
        send(src, "  frameoffset " + on(c.itemFrameOffsetCache)
                + "  展示框偏移：按 6 个方向共享不可变 Vec3");
        send(src, "  quadcopy    " + on(c.quadListCopy)
                + "  物品 quad 拷贝：跳过 ArrayList.addAll 的中间 toArray");
        send(src, "  chunksets   " + on(c.chunkTrackingPresize)
                + "  区块跟踪集合：按视距预扩容，减少加载期 rehash");
        send(src, "  bidi        " + on(c.bidiFastPath)
                + "  纯 LTR 文本：跳过 ICU Bidi 构造，RTL 自动回退");
        send(src, "  text        " + on(c.textLayoutCache)
                + "  StringSplitter.stringWidth 缓存（按字体实例隔离）");
        send(src, "  crafting    " + on(c.fastCraftingResult)
                + "  合成台复用上次匹配的配方，跳过配方表全量扫描");
        send(src, "  furnace     " + on(c.fastFurnaceRecipe)
                + "  熔炉缓存命中/未命中配方，避免每 tick 重扫配方表");
        send(src, "  recipeindex " + on(c.fastRecipeIndex)
                + "  配方倒排索引（crafting/smelting/blasting/smoking）");
        send(src, "  debugrender " + on(c.fastDebugRendererSkip)
                + "  F3 调试渲染器空闲时跳过（省每帧一次对象分配）");
        send(src, "  fov         " + on(c.fastFovShortCircuit)
                + "  FOV 缩放为 0 时短路修饰符计算");
        send(src, "  noupdate    " + on(c.disableUpdateChecks)
                + "  关闭 ModMenu / Meteor 标题页 / PresenceFootsteps 的更新检查");
        send(src, "  asynclog    " + on(AsyncLog.isInstalled())
                + "  异步日志：写日志只入队，落盘交给后台线程（硬崩溃可能丢最后几行）");
        send(src, "  logfilter   " + on(c.logFilter)
                + "  日志过滤：按规则文件丢弃噪音日志（规则 0 条时无影响）");
        send(src, "  fastip      " + on(c.fastIpPing)
                + "  纯 IP 服务器跳过反向 DNS 查询（ping/握手快 1~5 秒，域名不受影响）");
        send(src, "  —— 原版 Bug 修复 ——");
        send(src, "  piston      " + on(c.fixMovingPistonFlicker)
                + "  MC-256850 移动活塞不再被判为完整碰撞方块（消除邻面闪烁）");
        send(src, "  textdepth   " + on(c.fixTextBackgroundDepth)
                + "  MC-259812 文本背景不写深度（实体不再被文本框挡住）");
        send(src, "  vehicleteleport " + on(c.fixVehicleTeleportJitter)
                + "  乘客传送前先让载具摆放乘客（消除抖动）");
        send(src, "  respawnkeys " + on(c.fixRespawnResetToggleKeys)
                + "  MC-263293 重生后保留疾跑/潜行切换状态");
    }

    private static void logFilterStatus(FabricClientCommandSource src) {
        send(src, "日志过滤：" + (SanrOptRuntime.config().logFilter ? "[开]" : "[关]")
                + " · 规则 " + LogFilter.ruleCount() + " 条"
                + " · 已挂 " + LogFilter.attachedCount() + " 个 appender");
        send(src, "规则文件: " + LogFilter.file());
        send(src, "改完用 /sanr logfilter reload 立即生效；/sanr patch logfilter on|off 开关");
    }

    private static String on(boolean value) {
        return value ? "[开]" : "[关]";
    }

    private static void setPatch(FabricClientCommandSource src, String name, boolean value) {
        SanrOptConfig c = SanrOptRuntime.config();
        switch (name) {
            case "moreculling" -> c.moreCullingFilterPatch = value;
            case "morpherkey" -> c.morpherKey = value;
            case "morpherdedup" -> c.morpherModelDedup = value;
            case "meteorsys" -> c.meteorSystemsCache = value;
            case "lotustoast" -> c.lotusToastCache = value;
            case "chloridesort" -> c.chlorideSort = value;
            case "chlorideborderless" -> c.chlorideBorderlessOnly = value;
            case "sodiumcull" -> c.sodiumFaceCull = value;
            case "cellcache" -> c.halfmasaCellCache = value;
            case "xaerodims" -> c.xaeroDims = value;
            case "timefmt" -> c.malilibTimeFmt = value;
            case "borderless" -> c.borderless = value;
            case "carboniris" -> c.carbonIrisStubFix = value;
            case "bounds" -> c.guiBoundsScratch = value;
            case "matrix" -> c.glyphMatrixScratch = value;
            case "texture" -> c.glyphTextureScratch = value;
            case "frameoffset" -> c.itemFrameOffsetCache = value;
            case "quadcopy" -> c.quadListCopy = value;
            case "chunksets" -> c.chunkTrackingPresize = value;
            case "bidi" -> c.bidiFastPath = value;
            case "text" -> c.textLayoutCache = value;
            case "crafting" -> c.fastCraftingResult = value;
            case "furnace" -> c.fastFurnaceRecipe = value;
            case "recipeindex" -> c.fastRecipeIndex = value;
            case "debugrender" -> c.fastDebugRendererSkip = value;
            case "fov" -> c.fastFovShortCircuit = value;
            case "piston" -> c.fixMovingPistonFlicker = value;
            case "textdepth" -> c.fixTextBackgroundDepth = value;
            case "vehicleteleport" -> c.fixVehicleTeleportJitter = value;
            case "respawnkeys" -> c.fixRespawnResetToggleKeys = value;
            case "noupdate" -> c.disableUpdateChecks = value;
            case "asynclog" -> {
                c.asyncLogging = value;
                AsyncLog.setEnabled(value);
            }
            case "fastip" -> c.fastIpPing = value;
            case "logfilter" -> {
                c.logFilter = value;
                if (value) {
                    LogFilter.reload();
                    if (AsyncLog.isInstalled()) {
                        AsyncLog.attachFiltersToOriginals();
                    } else {
                        LogFilter.attachToRoot();
                    }
                } else {
                    LogFilter.detachAll();
                }
            }
            default -> {
                send(src, "未知补丁: " + name);
                return;
            }
        }
        c.save();
        send(src, "补丁 " + name + " 已" + (value ? "开启" : "关闭") + "（已保存到配置）");
        if ("text".equals(name) && !value) {
            SanrOptRuntime.reload();
        }
    }

    private static void setAllPatches(FabricClientCommandSource src, boolean value) {
        SanrOptConfig c = SanrOptRuntime.config();
        c.disableUpdateChecks = value;
        c.guiBoundsScratch = value;
        c.glyphMatrixScratch = value;
        c.glyphTextureScratch = value;
        c.itemFrameOffsetCache = value;
        c.quadListCopy = value;
        c.chunkTrackingPresize = value;
        c.bidiFastPath = value;
        c.moreCullingFilterPatch = value;
        c.morpherKey = value;
        c.morpherModelDedup = value;
        c.meteorSystemsCache = value;
        c.lotusToastCache = value;
        c.chlorideSort = value;
        c.chlorideBorderlessOnly = value;
        c.sodiumFaceCull = value;
        c.halfmasaCellCache = value;
        c.xaeroDims = value;
        c.malilibTimeFmt = value;
        c.borderless = value;
        c.carbonIrisStubFix = value;
        c.textLayoutCache = value;
        c.save();
        send(src, "全部补丁已" + (value ? "开启" : "关闭") + "（不含总开关与线程优先级）");
        if (!value) {
            SanrOptRuntime.reload();
        }
    }

    private static void setEnabled(FabricClientCommandSource src, boolean value) {
        SanrOptRuntime.config().enabled = value;
        SanrOptRuntime.config().save();
        send(src, value ? "SanrOpt 已开启" : "SanrOpt 已关闭（所有 mixin 变为纯透传）");
    }

    /** 只读探针：把 Carbon ① 内部为什么不实例化直接打出来。 */
    private static void carbonProbe(FabricClientCommandSource src) {
        try {
            Class<?> carbon = Class.forName("first.carbon.Carbon");
            Object generic = staticField(carbon, "GENERIC");
            Object renderer = staticField(carbon, "RENDERER");
            Object iris = staticField(carbon, "IRIS");
            Object dropped = staticField(carbon, "DROPPED");
            Object config = staticField(carbon, "CONFIG");
            send(src, "Carbon openGl=" + call(carbon, null, "openGl")
                    + " useB3d=" + call(carbon, null, "useB3d"));
            send(src, "IRIS canInstance=" + call(iris.getClass(), iris, "canInstance")
                    + " canSubmit=" + call(iris.getClass(), iris, "canSubmit")
                    + " active=" + field(iris, "active"));
            send(src, "DROPPED overridden=" + call(dropped.getClass(), dropped, "overridden")
                    + " (true 表示 Meteor/ASA/TweakerMore 让位)");
            send(src, "CONFIG enabled=" + configValue(config, "enabled")
                    + " optimizeDroppedItems=" + configValue(config, "optimizeDroppedItems")
                    + " skipVisibilityChecks=" + configValue(config, "skipVisibilityChecks"));
            send(src, "GENERIC " + dump(generic, "active", "failed", "instances", "drawCalls",
                    "totalInstances", "totalDraws"));
            send(src, "RENDERER " + dump(renderer, "active", "failed", "dedicated", "physics",
                    "instances", "collected", "drawCalls", "frame")
                    + " shadows=" + (field(renderer, "shadows") != null));
        } catch (Throwable t) {
            send(src, "Carbon probe failed: " + t);
        }
    }

    private static Object staticField(Class<?> owner, String name) throws Exception {
        java.lang.reflect.Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object field(Object target, String name) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        return "?";
    }

    private static Object configValue(Object config, String key) throws Exception {
        Object value = field(config, key);
        return value == null ? "?" : call(value.getClass(), value, "get");
    }

    private static Object call(Class<?> owner, Object target, String name) throws Exception {
        java.lang.reflect.Method m = owner.getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static String dump(Object target, String... names) {
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            try {
                sb.append(name).append('=').append(field(target, name)).append(' ');
            } catch (Exception e) {
                sb.append(name).append("=? ");
            }
        }
        return sb.toString().trim();
    }

    private static void send(FabricClientCommandSource src, String message) {
        src.sendFeedback(Component.literal(message));
    }
}
