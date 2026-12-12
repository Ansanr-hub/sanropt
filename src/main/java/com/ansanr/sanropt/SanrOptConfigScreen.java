package com.ansanr.sanropt;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * SanrOpt 配置界面。
 * <p>
 * 26.2 起绘制入口是 {@link #extractRenderState}（上下文 GuiGraphicsExtractor），
 * 父类只遍历绘制控件、不画背景，因此这里自己控制顺序：
 * 背景 → 标题 → 裁剪区内的行与控件 → 粘性分区标题 → 滚动条 → 底部按钮。
 * <p>
 * 动画全部基于 {@link Util#getMillis()} 做时长插值：开界面淡入、滚动平滑收敛、
 * 悬停高亮、改值闪烁。不新建线程、不注册监听器；静止时不重排控件。
 */
public final class SanrOptConfigScreen extends Screen {

    // ---- 布局 ----
    private static final int ROW_H = 22;
    private static final int SECTION_H = 26;
    private static final int HEADER_H = 30;
    private static final int FOOTER_H = 34;
    private static final int MARGIN = 12;
    private static final int TOGGLE_W = 90;
    private static final int NUM_BTN_W = 22;
    private static final int NUM_VAL_W = 44;
    private static final int SCROLLBAR_W = 4;

    // ---- 动画时长（毫秒） ----
    private static final float OPEN_MS = 200f;
    private static final float HOVER_MS = 90f;
    private static final float FLASH_MS = 320f;
    private static final float SCROLL_SETTLE_MS = 70f;

    // ---- 颜色（ARGB，必须带 alpha） ----
    private static final int C_TEXT = 0xFFFFFFFF;
    private static final int C_MUTED = 0xFFA0A0A0;
    private static final int C_ACCENT = 0xFFFFD080;
    private static final int C_VALUE = 0xFF8CF08C;
    private static final int C_STRIPE = 0x10FFFFFF;
    private static final int C_HOVER = 0x28FFFFFF;
    private static final int C_FLASH = 0x40FFE08C;
    private static final int C_SECTION = 0x38FFFFFF;
    private static final int C_STICKY_BG = 0xF0181818;
    private static final int C_LINE = 0x50FFFFFF;
    private static final int C_TRACK = 0x20FFFFFF;
    private static final int C_THUMB = 0x70FFFFFF;
    private static final int C_THUMB_HOT = 0xB0FFFFFF;

    private static final List<Boolean> TOGGLE_VALUES = List.of(Boolean.FALSE, Boolean.TRUE);
    private static final Component TXT_ON = Component.literal("开");
    private static final Component TXT_OFF = Component.literal("关");
    private static final List<Double> EMA_PRESETS = List.of(0.05, 0.08, 0.12, 0.2, 0.3, 0.5);
    private static final Map<Double, Component> EMA_TEXT = new HashMap<>();
    private static final long RESET_CONFIRM_MS = 5000L;

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<AbstractWidget> footer = new ArrayList<>();

    // ---- 滚动 ----
    private int scrollTarget;
    private double scroll;
    private int contentHeight;

    // ---- 动画状态 ----
    private long openMs;
    private long lastFrameMs;
    private int hoverIndex = -1;
    private float hoverAlpha;
    private boolean draggingScrollbar;

    // ---- 杂项 ----
    private long resetArmedAt;
    private Button resetButton;
    private String summary = "";

    public SanrOptConfigScreen(Screen parent) {
        super(Component.literal("SanrOpt 配置"));
        this.parent = parent;
    }

    // ================================================================== 行模型

    private abstract static class Row {
        final List<AbstractWidget> widgets = new ArrayList<>();
        int y;
        long flashAt;

        abstract int height();

        abstract void build(SanrOptConfigScreen screen);

        void setY(int y) {
            this.y = y;
            for (AbstractWidget w : widgets) {
                w.setY(y);
            }
        }

        void setAlpha(float a) {
            for (AbstractWidget w : widgets) {
                w.setAlpha(a);
            }
        }

        void setActive(boolean active) {
            for (AbstractWidget w : widgets) {
                w.active = active;
            }
        }

        /** 闪烁强度：1 = 刚变化，0 = 结束。 */
        float flash(long now) {
            if (flashAt == 0L) {
                return 0f;
            }
            float t = (now - flashAt) / FLASH_MS;
            return t >= 1f ? 0f : 1f - t;
        }
    }

    private static final class SectionRow extends Row {
        final Component label;

        SectionRow(Component label) {
            this.label = label;
        }

        @Override
        int height() {
            return SECTION_H;
        }

        @Override
        void build(SanrOptConfigScreen screen) {
        }
    }

    /** 循环按钮行：布尔开关与枚举共用。 */
    private static final class CycleRow<T> extends Row {
        final Component label;
        final Tooltip tooltip;
        final Function<T, Component> text;
        final Supplier<T> getter;
        final Consumer<T> setter;
        final List<T> values;
        final boolean reloadWhenOff;
        final boolean excludeFromAll;
        String cachedLabel;
        int cachedLabelWidth;

        CycleRow(Component label, Tooltip tooltip, Function<T, Component> text,
                 Supplier<T> getter, Consumer<T> setter, List<T> values,
                 boolean reloadWhenOff, boolean excludeFromAll) {
            this.label = label;
            this.tooltip = tooltip;
            this.text = text;
            this.getter = getter;
            this.setter = setter;
            this.values = values;
            this.reloadWhenOff = reloadWhenOff;
            this.excludeFromAll = excludeFromAll;
        }

        @Override
        int height() {
            return ROW_H;
        }

        @Override
        void build(SanrOptConfigScreen screen) {
            CycleButton<T> button = CycleButton.<T>builder(text, getter)
                    .withValues(values)
                    .displayOnlyValue()
                    .create(screen.width - MARGIN - TOGGLE_W, y, TOGGLE_W, ROW_H - 4,
                            Component.empty(), (b, v) -> screen.onCycle(this, v));
            button.setTooltip(tooltip);
            widgets.add(screen.add(button));
        }
    }

    /** 数值行：[−] 值 [+]。 */
    private static final class NumberRow extends Row {
        final Component label;
        final Tooltip tooltip;
        final Supplier<Integer> getter;
        final Consumer<Integer> setter;
        final int min;
        final int max;
        final int step;
        private int cachedValue = Integer.MIN_VALUE;
        private String cachedText = "0";

        NumberRow(Component label, Tooltip tooltip, Supplier<Integer> getter,
                  Consumer<Integer> setter, int min, int max, int step) {
            this.label = label;
            this.tooltip = tooltip;
            this.getter = getter;
            this.setter = setter;
            this.min = min;
            this.max = max;
            this.step = step;
        }

        @Override
        int height() {
            return ROW_H;
        }

        @Override
        void build(SanrOptConfigScreen screen) {
            int right = screen.width - MARGIN;
            Button plus = Button.builder(Component.literal("+"), b -> screen.onAdjust(this, step))
                    .bounds(right - NUM_BTN_W, y, NUM_BTN_W, ROW_H - 4).build();
            Button minus = Button.builder(Component.literal("-"), b -> screen.onAdjust(this, -step))
                    .bounds(right - NUM_BTN_W - NUM_VAL_W - NUM_BTN_W, y, NUM_BTN_W, ROW_H - 4).build();
            plus.setTooltip(tooltip);
            minus.setTooltip(tooltip);
            widgets.add(screen.add(plus));
            widgets.add(screen.add(minus));
        }

        int value() {
            Integer v = getter.get();
            if (v == null) {
                return min;
            }
            return Math.max(min, Math.min(max, v));
        }

        String text() {
            int v = value();
            if (v != cachedValue) {
                cachedValue = v;
                cachedText = Integer.toString(v);
            }
            return cachedText;
        }
    }

    // ================================================================== 行定义

    private void buildRows() {
        SanrOptConfig c = SanrOptRuntime.config();
        rows.clear();

        rows.add(new SectionRow(Component.literal("基础")));
        rows.add(toggle("总开关", "关闭后所有优化立即变为纯透传，恢复原版行为。", () -> cfg().enabled, v -> cfg().enabled = v, true));
        rows.add(toggle("诊断采样", "帧时间 / GC / 内存采样。只用于 /sanr 命令查询，不占屏幕。", () -> cfg().diagnostics, v -> cfg().diagnostics = v, true));
        rows.add(toggle("详细日志", "在日志里输出更多调试信息。不参与「全部开启 / 全部关闭」。", () -> cfg().verbose, v -> cfg().verbose = v, true));
        rows.add(toggle("线程优先级调度", "把渲染线程提到高于普通优先级，和上百个后台线程抢 CPU 时先拿时间片。某些驱动上可能适得其反。", () -> cfg().threadPriority, v -> cfg().threadPriority = v, true));
        rows.add(number("渲染线程优先级", "只升不降。原版在 >4 核时已设为 10。范围 0-10。", () -> cfg().renderThreadPriority, v -> cfg().renderThreadPriority = v, 0, 10, 1));
        rows.add(number("服务端线程优先级", "0 = 不调整（尊重原版自身的 8）。范围 0-10。", () -> cfg().serverThreadPriority, v -> cfg().serverThreadPriority = v, 0, 10, 1));

        rows.add(new SectionRow(Component.literal("原版优化")));
        rows.add(toggle("文本宽度缓存", "StringSplitter.stringWidth 缓存，按字体实例隔离。关闭时会重载并清空缓存。", () -> cfg().textLayoutCache, v -> cfg().textLayoutCache = v, true, false));
        rows.add(toggle("字形矩阵复用", "每个字形不再 new Matrix4f，改用线程内 scratch。", () -> cfg().glyphMatrixScratch, v -> cfg().glyphMatrixScratch = v, false));
        rows.add(toggle("字形纹理设置复用", "同一组纹理/采样器引用不再每次新建 TextureSetup。", () -> cfg().glyphTextureScratch, v -> cfg().glyphTextureScratch = v, false));
        rows.add(toggle("GUI 包围盒复用", "transformMaxBounds 不再 new 4 个 Vector2f。", () -> cfg().guiBoundsScratch, v -> cfg().guiBoundsScratch = v, false));
        rows.add(toggle("展示框偏移复用", "物品展示框 6 个方向共享不可变 Vec3。", () -> cfg().itemFrameOffsetCache, v -> cfg().itemFrameOffsetCache = v, false));
        rows.add(toggle("物品 quad 拷贝", "跳过 ArrayList.addAll 的中间 toArray。", () -> cfg().quadListCopy, v -> cfg().quadListCopy = v, false));
        rows.add(toggle("区块集合预扩容", "区块跟踪集合按视距预扩容，减少加载期 rehash。", () -> cfg().chunkTrackingPresize, v -> cfg().chunkTrackingPresize = v, false));
        rows.add(toggle("纯 LTR 文本快速路径", "纯 LTR 文本跳过 ICU Bidi 构造，遇到 RTL 自动回退。", () -> cfg().bidiFastPath, v -> cfg().bidiFastPath = v, false));
        rows.add(toggle("合成结果复用", "合成台：上一次匹配的配方仍然有效时直接复用，跳过上千条配方的全量扫描。行为与原版一致。", () -> cfg().fastCraftingResult, v -> cfg().fastCraftingResult = v, false));
        rows.add(toggle("熔炉配方缓存", "熔炉/高炉/烟熏炉：缓存命中与未命中的配方，不可冶炼物品不再每 tick 重扫配方表。", () -> cfg().fastFurnaceRecipe, v -> cfg().fastFurnaceRecipe = v, false));
        rows.add(toggle("配方倒排索引", "按输入物品直接取候选配方，合成/冶炼类查询不再遍历整张配方表。索引随配方重载自动重建。", () -> cfg().fastRecipeIndex, v -> cfg().fastRecipeIndex = v, false));
        rows.add(toggle("F3 调试渲染器空闲跳过", "没开任何调试渲染器时跳过 emitGizmos，省掉每帧一次的匿名对象分配；开启 F3 调试项时照常刷新。", () -> cfg().fastDebugRendererSkip, v -> cfg().fastDebugRendererSkip = v, false));
        rows.add(toggle("FOV 常量短路", "FOV 效果缩放为 0 时直接返回原版同值结果，跳过修饰符计算。", () -> cfg().fastFovShortCircuit, v -> cfg().fastFovShortCircuit = v, false));

        rows.add(new SectionRow(Component.literal("第三方 Mod 补丁")));
        rows.add(toggle("MoreCulling 过滤优化", "onlySomeFaces 不 new Vec3，quad 过滤改 bitmask 单遍。只优化实现，不改剔除决策。", () -> cfg().moreCullingFilterPatch, v -> cfg().moreCullingFilterPatch = v, false));
        rows.add(toggle("Morpher 键构造", "canonicalKey 去正则，单遍构造。", () -> cfg().morpherKey, v -> cfg().morpherKey = v, false));
        rows.add(toggle("Morpher 模型判重", "同 modelId 已加载时跳过刷新，避免假人每 tick 把动画重置回第 0 帧。", () -> cfg().morpherModelDedup, v -> cfg().morpherModelDedup = v, false));
        rows.add(toggle("Meteor 查询缓存", "Systems.get 与 Modules.get(Class) 的线程内多槽缓存。Meteor 在逐方块路径上会反复查表，缓存只省掉查表本身，返回值不变。", () -> cfg().meteorSystemsCache, v -> cfg().meteorSystemsCache = v, false));
        rows.add(toggle("Lotus 提示缓存", "StatusToast 模块名小写缓存。", () -> cfg().lotusToastCache, v -> cfg().lotusToastCache = v, false));
        rows.add(toggle("Chloride 排序优化", "实体数量限制排序：比较前缓存 player，公式不变。", () -> cfg().chlorideSort, v -> cfg().chlorideSort = v, false));
        rows.add(toggle("Chloride 只留无边框", "完全旁路 Chloride 的实体限制，只保留无边框（给 Carbon Vulkan 让路）。", () -> cfg().chlorideBorderlessOnly, v -> cfg().chlorideBorderlessOnly = v, false));
        rows.add(toggle("Sodium 面剔除旁路", "Xray 未开启时旁路 shouldDrawSide 上的 MixinExtras 回调分配。", () -> cfg().sodiumFaceCull, v -> cfg().sodiumFaceCull = v, false));
        rows.add(toggle("halfmasa 单元缓存", "实体聚合 Cell 三元坐标按值缓存，省 27×N 次分配。", () -> cfg().halfmasaCellCache, v -> cfg().halfmasaCellCache = v, false));
        rows.add(toggle("Xaero 维度拷贝", "维度集合拷贝去 toArray 中间数组。", () -> cfg().xaeroDims, v -> cfg().xaeroDims = v, false));
        rows.add(toggle("malilib 时间格式缓存", "DateTimeFormatter 按 pattern+locale 缓存。", () -> cfg().malilibTimeFmt, v -> cfg().malilibTimeFmt = v, false));
        rows.add(toggle("Carbon Iris 误判修复", "没装 Iris 时强制 IRIS.active=false，让 Carbon 真正启用实例化。", () -> cfg().carbonIrisStubFix, v -> cfg().carbonIrisStubFix = v, false));

        rows.add(toggle("关闭更新检查", "关掉 ModMenu / Meteor 标题页 / PresenceFootsteps 的后台更新请求。\n它们本来就在后台线程，不影响启动耗时，只减少请求与日志噪音。", () -> cfg().disableUpdateChecks, v -> cfg().disableUpdateChecks = v, false));
        rows.add(toggle("异步日志", "写日志只入队，落盘交给后台线程，避免刷日志时卡住主线程。\n注意：硬崩溃时队列里未落盘的最后几行会丢，排障期建议关闭。", () -> cfg().asyncLogging, v -> { cfg().asyncLogging = v; AsyncLog.setEnabled(v); }, false));
        rows.add(toggle("快速 IP ping", "纯 IP 地址（如 192.168.2.10）跳过反向 DNS 查询，\n服务器列表 ping 与连接握手可快 1~5 秒。域名地址不受影响。", () -> cfg().fastIpPing, v -> cfg().fastIpPing = v, true));
        rows.add(toggle("日志过滤", "按 config/sanropt-logfilter.txt 的规则丢弃噪音日志。\n规则为空时没有任何影响；改完规则用 /sanr logfilter reload 生效。", () -> cfg().logFilter, v -> {
            cfg().logFilter = v;
            if (v) {
                LogFilter.reload();
                if (AsyncLog.isInstalled()) {
                    AsyncLog.attachFiltersToOriginals();
                } else {
                    LogFilter.attachToRoot();
                }
            } else {
                LogFilter.detachAll();
            }
        }, true));

        rows.add(new SectionRow(Component.literal("原版 Bug 修复")));
        rows.add(toggle("活塞移动闪烁", "MC-256850：移动中的活塞不再被当作完整碰撞方块，相邻面不会反复剔除/显示。", () -> cfg().fixMovingPistonFlicker, v -> cfg().fixMovingPistonFlicker = v, true));
        rows.add(toggle("文本框遮挡实体", "MC-259812：文本背景管道不再写深度，其后实体不再被挡住。", () -> cfg().fixTextBackgroundDepth, v -> cfg().fixTextBackgroundDepth = v, true));
        rows.add(toggle("乘客传送抖动", "乘客被传送时先让载具重新摆放乘客，消除一帧抖动。", () -> cfg().fixVehicleTeleportJitter, v -> cfg().fixVehicleTeleportJitter = v, true));
        rows.add(toggle("重生保留疾跑/潜行", "MC-263293：重生后不重置切换式按键状态（原版辅助功能同款）。", () -> cfg().fixRespawnResetToggleKeys, v -> cfg().fixRespawnResetToggleKeys = v, true));

        rows.add(new SectionRow(Component.literal("诊断参数")));
        rows.add(toggle("粒子生成探针", "只读探针，不改变任何粒子行为。不参与「全部开启 / 全部关闭」。", () -> cfg().particleProbe, v -> cfg().particleProbe = v, true));
        rows.add(number("采样窗口（帧）", "帧时间环形缓冲大小，改动立即重建。范围 60-2000。", () -> cfg().windowSize, v -> cfg().windowSize = v, 60, 2000, 20));
        rows.add(number("卡顿阈值（毫秒）", "判定为卡顿尖峰的帧时间阈值。范围 5-1000。", () -> (int) cfg().spikeFrameTimeMs, v -> cfg().spikeFrameTimeMs = v, 5, 1000, 5));

        // 把当前值并入候选列表：避免配置里的值不在预设中时，循环跳到错误档位。
        List<Double> emaValues = new ArrayList<>(EMA_PRESETS);
        double current = round2(c.frameEmaAlpha);
        if (!emaValues.contains(current)) {
            emaValues.add(current);
            emaValues.sort(Double::compare);
        }
        rows.add(new CycleRow<>(Component.literal("EMA 平滑系数"),
                Tooltip.create(Component.literal("越大越灵敏。只提供常用档位，当前值会并入列表。")),
                v -> EMA_TEXT.computeIfAbsent(v, d -> Component.literal(String.format(Locale.ROOT, "%.2f", d))),
                () -> round2(cfg().frameEmaAlpha),
                v -> cfg().frameEmaAlpha = v,
                emaValues, false, true));

        contentHeight = 0;
        for (Row r : rows) {
            contentHeight += r.height();
        }
        refreshSummary();
    }

    /** 每次都取当前配置实例：/sanr reload 会替换对象，闭包不能缓存旧引用。 */
    private static SanrOptConfig cfg() {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null) {
            c = new SanrOptConfig();
            SanrOptRuntime.init(c);
        }
        return c;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private CycleRow<Boolean> toggle(String label, String tip, Supplier<Boolean> getter,
                                     Consumer<Boolean> setter, boolean excludeFromAll) {
        return new CycleRow<>(Component.literal(label), Tooltip.create(Component.literal(tip)),
                v -> Boolean.TRUE.equals(v) ? TXT_ON : TXT_OFF,
                getter, setter, TOGGLE_VALUES, false, excludeFromAll);
    }

    private CycleRow<Boolean> toggle(String label, String tip, Supplier<Boolean> getter,
                                     Consumer<Boolean> setter, boolean reloadWhenOff, boolean excludeFromAll) {
        return new CycleRow<>(Component.literal(label), Tooltip.create(Component.literal(tip)),
                v -> Boolean.TRUE.equals(v) ? TXT_ON : TXT_OFF,
                getter, setter, TOGGLE_VALUES, reloadWhenOff, excludeFromAll);
    }

    private NumberRow number(String label, String tip, Supplier<Integer> getter,
                             Consumer<Integer> setter, int min, int max, int step) {
        return new NumberRow(Component.literal(label), Tooltip.create(Component.literal(tip)),
                getter, setter, min, max, step);
    }

    /** 标题右侧的开/总计数；只在开关变化时重算，不每帧拼串。 */
    private void refreshSummary() {
        int on = 0;
        int total = 0;
        for (Row r : rows) {
            if (r instanceof CycleRow<?> c && c.values == TOGGLE_VALUES) {
                total++;
                if (Boolean.TRUE.equals(c.getter.get())) {
                    on++;
                }
            }
        }
        summary = "开 " + on + " / " + total;
    }

    // ================================================================== 事件

    private <T extends AbstractWidget> T add(T widget) {
        addRenderableWidget(widget);
        return widget;
    }

    private <T> void onCycle(CycleRow<T> row, T value) {
        row.setter.accept(value);
        row.flashAt = Util.getMillis();
        SanrOptRuntime.config().save();
        refreshSummary();
        if (row.reloadWhenOff && !Boolean.TRUE.equals(value)) {
            SanrOptRuntime.reload();
            rebuildWidgets();
        }
    }

    private void onAdjust(NumberRow row, int delta) {
        int v = Math.max(row.min, Math.min(row.max, row.value() + delta));
        row.setter.accept(v);
        row.flashAt = Util.getMillis();
        SanrOptRuntime.config().validate();
        SanrOptRuntime.config().save();
        // 采样窗口变化时重建帧时间环形缓冲；窗口未变时 ensureWindow 是空操作。
        SanrOptRuntime.init(SanrOptRuntime.config());
    }

    /** 只改补丁开关，不含总开关 / 线程优先级 / 诊断 / 探针，与 /sanr patch all 一致。 */
    private void setAllPatches(boolean value) {
        long now = Util.getMillis();
        for (Row r : rows) {
            if (r instanceof CycleRow<?> c && !c.excludeFromAll && c.values == TOGGLE_VALUES) {
                @SuppressWarnings("unchecked")
                CycleRow<Boolean> t = (CycleRow<Boolean>) c;
                t.setter.accept(value);
                t.flashAt = now;
            }
        }
        SanrOptRuntime.config().save();
        SanrOptRuntime.reload();
        rebuildWidgets();
    }

    private void resetDefaults() {
        long now = Util.getMillis();
        if (now - resetArmedAt > RESET_CONFIRM_MS) {
            resetArmedAt = now;
            if (resetButton != null) {
                resetButton.setMessage(Component.literal("再点一次确认"));
            }
            return;
        }
        resetArmedAt = 0L;
        SanrOptRuntime.init(new SanrOptConfig());
        SanrOptRuntime.config().save();
        rebuildWidgets();
    }

    // ================================================================== 生命周期

    @Override
    public void added() {
        super.added();
        openMs = Util.getMillis();
        lastFrameMs = 0L;
    }

    @Override
    protected void init() {
        // 幂等：重复初始化时先清空，避免控件叠加。
        clearWidgets();
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null) {
            c = new SanrOptConfig();
            SanrOptRuntime.init(c);
        }
        buildRows();
        for (Row r : rows) {
            r.build(this);
        }

        footer.clear();
        draggingScrollbar = false;
        hoverIndex = -1;
        hoverAlpha = 0f;

        int gap = 6;
        int bw = Math.min(120, (width - MARGIN * 2 - gap * 3) / 4);
        int by = height - FOOTER_H + 6;
        int bh = FOOTER_H - 12;
        footer.add(add(Button.builder(Component.literal("全部开启"), b -> setAllPatches(true))
                .tooltip(Tooltip.create(Component.literal("打开所有补丁开关。不含总开关、线程优先级与诊断项。")))
                .bounds(MARGIN, by, bw, bh).build()));
        footer.add(add(Button.builder(Component.literal("全部关闭"), b -> setAllPatches(false))
                .tooltip(Tooltip.create(Component.literal("关闭所有补丁开关。不含总开关、线程优先级与诊断项。")))
                .bounds(MARGIN + bw + gap, by, bw, bh).build()));
        resetArmedAt = 0L;
        resetButton = add(Button.builder(Component.literal("恢复默认"), b -> resetDefaults())
                .tooltip(Tooltip.create(Component.literal("把所有设置恢复成默认值。需要点两次确认。")))
                .bounds(MARGIN + (bw + gap) * 2, by, bw, bh).build());
        footer.add(resetButton);
        footer.add(add(Button.builder(Component.literal("完成"), b -> onClose())
                .bounds(width - MARGIN - bw, by, bw, bh).build()));

        clampScroll();
        layout();
    }

    @Override
    public void removed() {
        // 主动断开屏幕对控件树的引用，被丢弃时不留下多余可达对象。
        rows.clear();
        footer.clear();
        contentHeight = 0;
        draggingScrollbar = false;
        hoverIndex = -1;
        super.removed();
    }

    // ================================================================== 滚动

    private int visibleHeight() {
        return height - HEADER_H - FOOTER_H;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - visibleHeight());
    }

    private void clampScroll() {
        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
    }

    private int thumbHeight() {
        int trackH = Math.max(1, visibleHeight());
        return Math.max(16, (int) ((long) trackH * visibleHeight() / Math.max(1, contentHeight)));
    }

    /** 摆放控件；只有完整落在可见区内的行才响应点击，避免拦截底部按钮。 */
    private void layout() {
        int top = HEADER_H;
        int bottom = height - FOOTER_H;
        int yTop = top - (int) Math.round(scroll);
        for (Row r : rows) {
            r.setY(yTop);
            r.setActive(yTop >= top && yTop + ROW_H <= bottom);
            yTop += r.height();
        }
    }

    private void scrollTo(int target) {
        scrollTarget = Math.max(0, Math.min(maxScroll(), target));
    }

    private boolean overScrollbar(double mx, double my) {
        return maxScroll() > 0
                && mx >= width - MARGIN - SCROLLBAR_W - 2 && mx <= width - MARGIN
                && my >= HEADER_H && my <= height - FOOTER_H;
    }

    private void dragScrollbarTo(double my) {
        int top = HEADER_H;
        int trackH = Math.max(1, visibleHeight());
        int th = thumbHeight();
        double ratio = (my - top - th / 2.0) / Math.max(1, trackH - th);
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        scrollTarget = (int) Math.round(ratio * maxScroll());
        scroll = scrollTarget; // 拖拽直接跟手
        layout();
    }

    // ================================================================== 输入

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() > 0) {
            scrollTo(scrollTarget - (int) (scrollY * 36));
        }
        // 内容不足一屏时也吃掉滚轮，避免滚到按钮上误改数值。
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && overScrollbar(event.x(), event.y())) {
            draggingScrollbar = true;
            dragScrollbarTo(event.y());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar) {
            dragScrollbarTo(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
            scrollTo(scrollTarget + visibleHeight() * 3 / 4);
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP) {
            scrollTo(scrollTarget - visibleHeight() * 3 / 4);
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME) {
            scrollTo(0);
            return true;
        }
        if (key == GLFW.GLFW_KEY_END) {
            scrollTo(maxScroll());
            return true;
        }
        return super.keyPressed(event);
    }

    // ================================================================== 绘制

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float dt = lastFrameMs == 0L ? 16f : Math.min(64f, now - lastFrameMs);
        lastFrameMs = now;

        // 开场淡入
        float open = OPEN_MS <= 0f ? 1f : Math.min(1f, (now - openMs) / OPEN_MS);
        float openEase = easeOutCubic(open);

        // 平滑滚动
        double diff = scrollTarget - scroll;
        if (Math.abs(diff) > 0.3) {
            scroll += diff * Math.min(1.0, dt / SCROLL_SETTLE_MS);
            layout();
        } else if (scroll != scrollTarget) {
            scroll = scrollTarget;
            layout();
        }

        // 悬停行（拖滚动条时不显示）
        int hover = draggingScrollbar ? -1 : rowAt(mouseY);
        if (hover != hoverIndex) {
            hoverIndex = hover;
            hoverAlpha = 0f;
        }
        hoverAlpha = hover < 0
                ? Math.max(0f, hoverAlpha - dt / HOVER_MS)
                : Math.min(1f, hoverAlpha + dt / HOVER_MS);

        // 背景与模糊由 Screen.extractRenderStateWithTooltipAndSubtitles 统一处理，
        // 这里再调一次会触发 "Can only blur once per frame"。
        // 窗口极窄时保证裁剪矩形不退化成反向矩形
        int left = Math.max(0, Math.min(MARGIN, width - 2));
        int right = Math.max(left + 1, width - MARGIN);
        int top = HEADER_H;
        int bottom = Math.max(HEADER_H + 1, height - FOOTER_H);
        int titleY = 9 - (int) ((1f - openEase) * 6f);

        g.centeredText(font, title, width / 2, titleY, withAlpha(C_TEXT, openEase));
        if (!summary.isEmpty()) {
            g.text(font, summary, width - MARGIN - font.width(summary), titleY + 1,
                    withAlpha(C_MUTED, openEase * 0.95f));
        }
        g.fill(MARGIN, HEADER_H - 2, width - MARGIN, HEADER_H - 1, withAlpha(C_LINE, openEase));

        g.enableScissor(left, top, right, bottom);

        Row hovered = hoverIndex >= 0 && hoverIndex < rows.size() ? rows.get(hoverIndex) : null;
        int idx = 0;
        for (Row r : rows) {
            boolean visible = r.y + r.height() > top && r.y < bottom;
            if (visible) {
                if ((idx & 1) == 0 && !(r instanceof SectionRow)) {
                    g.fill(MARGIN, r.y, width - MARGIN, r.y + r.height(), withAlpha(C_STRIPE, openEase));
                }
                float flash = r.flash(now);
                if (flash > 0f) {
                    g.fill(MARGIN, r.y, width - MARGIN, r.y + r.height(), withAlpha(C_FLASH, flash * openEase));
                }
                if (r == hovered && hoverAlpha > 0f) {
                    g.fill(MARGIN, r.y, width - MARGIN, r.y + r.height(), withAlpha(C_HOVER, hoverAlpha * openEase));
                    g.fill(MARGIN, r.y, MARGIN + 2, r.y + r.height(), withAlpha(C_ACCENT, hoverAlpha * openEase));
                }
                r.setAlpha(openEase);
                for (AbstractWidget w : r.widgets) {
                    w.extractRenderState(g, mouseX, mouseY, partialTick);
                }
                if (r instanceof SectionRow s) {
                    g.fill(MARGIN, s.y + 4, width - MARGIN, s.y + SECTION_H - 6, withAlpha(C_SECTION, openEase));
                    g.text(font, s.label, MARGIN + 6, s.y + 9, withAlpha(C_ACCENT, openEase));
                } else if (r instanceof CycleRow<?> c) {
                    drawLabel(g, c, c.y, openEase);
                } else if (r instanceof NumberRow n) {
                    drawLabel(g, n.label, n.y, openEase);
                    g.centeredText(font, n.text(),
                            width - MARGIN - NUM_BTN_W - NUM_VAL_W / 2, n.y + 5, withAlpha(C_VALUE, openEase));
                }
            }
            idx++;
        }

        // 粘性分区标题：当前分区标题滚出顶部后钉在列表顶端
        SectionRow sticky = null;
        for (Row r : rows) {
            if (r instanceof SectionRow s) {
                if (s.y <= top) {
                    sticky = s;
                } else {
                    break;
                }
            }
        }
        if (sticky != null && sticky.y < top) {
            g.fill(MARGIN, top, width - MARGIN, top + SECTION_H - 6, withAlpha(C_STICKY_BG, openEase));
            g.fill(MARGIN, top + SECTION_H - 6, width - MARGIN, top + SECTION_H - 5, withAlpha(C_LINE, openEase));
            g.text(font, sticky.label, MARGIN + 6, top + 6, withAlpha(C_ACCENT, openEase));
        }

        // 滚动条
        if (maxScroll() > 0) {
            int trackH = visibleHeight();
            int th = thumbHeight();
            g.fill(width - MARGIN - SCROLLBAR_W, top, width - MARGIN, bottom, withAlpha(C_TRACK, openEase));
            int thumbY = top + (int) ((long) (trackH - th) * Math.round(scroll) / Math.max(1, maxScroll()));
            boolean hot = draggingScrollbar || overScrollbar(mouseX, mouseY);
            g.fill(width - MARGIN - SCROLLBAR_W, thumbY, width - MARGIN, thumbY + th,
                    withAlpha(hot ? C_THUMB_HOT : C_THUMB, openEase));
        }
        g.disableScissor();

        // 底部固定按钮
        g.fill(MARGIN, bottom, width - MARGIN, bottom + 1, withAlpha(C_LINE, openEase));
        for (AbstractWidget w : footer) {
            w.setAlpha(openEase);
            w.extractRenderState(g, mouseX, mouseY, partialTick);
        }
    }

    /** 鼠标所在行；只在列表区域内、且不在滚动条上时有效。 */
    private int rowAt(double mouseY) {
        int top = HEADER_H;
        int bottom = height - FOOTER_H;
        if (mouseY < top || mouseY >= bottom) {
            return -1;
        }
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r instanceof SectionRow) {
                continue;
            }
            if (mouseY >= r.y && mouseY < r.y + r.height() && r.y + r.height() > top) {
                return i;
            }
        }
        return -1;
    }

    private void drawLabel(GuiGraphicsExtractor g, CycleRow<?> row, int y, float alpha) {
        int maxW = width - MARGIN - TOGGLE_W - (MARGIN + 6) - 6;
        if (row.cachedLabel == null || row.cachedLabelWidth != maxW) {
            String s = row.label.getString();
            if (font.width(s) > maxW) {
                s = font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("..."))) + "...";
            }
            row.cachedLabel = s;
            row.cachedLabelWidth = maxW;
        }
        g.text(font, row.cachedLabel, MARGIN + 6, y + 5, withAlpha(C_TEXT, alpha));
    }

    private void drawLabel(GuiGraphicsExtractor g, Component label, int y, float alpha) {
        int maxW = width - MARGIN - TOGGLE_W - (MARGIN + 6) - 6;
        String s = label.getString();
        if (font.width(s) > maxW) {
            s = font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("..."))) + "...";
        }
        g.text(font, s, MARGIN + 6, y + 5, withAlpha(C_TEXT, alpha));
    }

    private static float easeOutCubic(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static int withAlpha(int color, float a) {
        int alpha = Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a)));
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
