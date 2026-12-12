package com.ansanr.sanropt;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.core.filter.Filterable;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AsyncAppender;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.config.Configuration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 日志过滤（对标 Async Logger 的 filtering 功能）。
 *
 * 规则写在 config/sanropt-logfilter.txt，一行一条，条件之间是「并且」：
 *   drop level<=DEBUG                     丢弃 DEBUG 及更啰嗦的日志
 *   drop logger=me.decce.ixeris           丢弃该 logger 前缀的所有日志
 *   drop logger~^net\.minecraft\.client   按正则匹配 logger
 *   drop msg=Timed out waiting            消息包含子串
 *   drop msg~^\\[spark\\]                  消息匹配正则
 *
 * 关键点：过滤器挂在「真正的输出 appender」上。
 * 开启异步日志时，那个 appender 由 log4j 的后台线程调用，
 * 所以过滤也在后台线程执行，调用方零开销——和 Async Logger 的行为一致。
 * 关掉异步日志时，过滤会在写日志的线程上执行，但只是几次字符串比较，代价很小。
 */
public final class LogFilter {

    /** 已挂过过滤器的 appender，避免重复添加造成链式叠加。 */
    private static final Set<Appender> ATTACHED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static final String FILE_NAME = "sanropt-logfilter.txt";

    private static volatile List<Rule> rules = List.of();

    private LogFilter() {
    }

    public static int ruleCount() {
        return rules.size();
    }

    /** 规则文件路径（配置目录下）。 */
    public static Path file() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** 读规则；文件不存在时写一份带注释的模板。 */
    public static synchronized void load() {
        Path path = file();
        try {
            if (!Files.exists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, TEMPLATE, StandardCharsets.UTF_8);
            }
            parse(Files.readAllLines(path, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            rules = List.of();
            SanrOpt.LOGGER.warn("[SanrOpt] 日志过滤规则读取失败，已按「不过滤」运行: {}", t.toString());
        }
    }

    /** 热重载规则。 */
    public static synchronized int reload() {
        load();
        return rules.size();
    }

    private static void parse(List<String> lines) {
        List<Rule> parsed = new ArrayList<>();
        int bad = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2 || !"drop".equalsIgnoreCase(parts[0])) {
                continue;
            }

            Rule rule = new Rule();
            boolean ok = true;

            for (int i = 1; i < parts.length; i++) {
                String token = parts[i];
                try {
                    if (token.startsWith("level<=")) {
                        rule.maxVerbose = levelOf(token.substring(7));
                    } else if (token.startsWith("level>=")) {
                        rule.minSevere = levelOf(token.substring(7));
                    } else if (token.startsWith("level=")) {
                        rule.exactLevel = levelOf(token.substring(6));
                    } else if (token.startsWith("logger~")) {
                        rule.loggerRegex = Pattern.compile(token.substring(7));
                    } else if (token.startsWith("logger=")) {
                        rule.loggerPrefix = token.substring(7);
                    } else if (token.startsWith("msg~")) {
                        rule.msgRegex = Pattern.compile(token.substring(4));
                    } else if (token.startsWith("msg=")) {
                        rule.msgContains = token.substring(4).replace('_', ' ');
                    } else {
                        ok = false;
                    }
                } catch (IllegalArgumentException e) {
                    // Level.valueOf / Pattern.compile 都抛 IllegalArgumentException
                    ok = false;
                }
            }

            if (ok && !rule.isEmpty()) {
                parsed.add(rule);
            } else {
                bad++;
            }
        }
        rules = List.copyOf(parsed);

        // 静默丢弃是最坑的：用户以为规则生效了，其实一条都没挂上。
        if (bad > 0) {
            SanrOpt.LOGGER.warn("[SanrOpt] 日志过滤有 {} 行无法解析（已忽略）。"
                    + "检查语法：条件之间用空格分隔，含空格的消息请写成 msg=Timed_out_waiting 这种下划线形式", bad);
        }
    }

    /** Level.valueOf 区分大小写，这里统一转大写，避免写 debug 就整条规则失效。 */
    private static int levelOf(String text) {
        return Level.valueOf(text.trim().toUpperCase(java.util.Locale.ROOT)).intLevel();
    }

    /** 当前已挂上过滤器的 appender 数量。 */
    public static int attachedCount() {
        return ATTACHED.size();
    }

    /** 把过滤器挂到 appender 上（幂等）。异步日志开启时应挂在被包装的原始 appender 上。 */
    public static void attach(Appender appender) {
        if (appender == null || appender instanceof AsyncAppender) {
            return;
        }
        if (!ATTACHED.add(appender)) {
            return;
        }
        try {
            if (appender instanceof Filterable filterable) {
                filterable.addFilter(INSTANCE);
            } else {
                ATTACHED.remove(appender);
            }
        } catch (Throwable t) {
            ATTACHED.remove(appender);
        }
    }

    /** 关闭异步日志、或从未开启时：过滤直接挂在 root 的 appender 上。 */
    public static void attachToRoot() {
        try {
            LoggerContext ctx = (LoggerContext) org.apache.logging.log4j.LogManager.getContext(false);
            Configuration cfg = ctx.getConfiguration();
            for (Appender appender : cfg.getRootLogger().getAppenders().values()) {
                attach(appender);
            }
        } catch (Throwable t) {
            SanrOpt.LOGGER.warn("[SanrOpt] 日志过滤器挂载失败: {}", t.toString());
        }
    }

    private static final AbstractFilter INSTANCE = new SanrFilter();

    static {
        // 不 start 的话 isStarted() 为 false，个别 appender 会直接跳过该过滤器。
        INSTANCE.start();
    }

    private static final class SanrFilter extends AbstractFilter {
        @Override
        public Result filter(LogEvent event) {
            if (event == null) {
                return Result.NEUTRAL;
            }
            List<Rule> snapshot = rules;
            if (snapshot.isEmpty()) {
                return Result.NEUTRAL;
            }
            for (Rule rule : snapshot) {
                if (rule.matches(event)) {
                    return Result.DENY;
                }
            }
            return Result.NEUTRAL;
        }
    }

    /** 关闭过滤时把已挂的过滤器摘掉。 */
    public static void detachAll() {
        for (Appender appender : ATTACHED) {
            try {
                if (appender instanceof Filterable filterable) {
                    filterable.removeFilter(INSTANCE);
                }
            } catch (Throwable ignored) {
                // 单个失败无所谓，下一次启动会重新计算
            }
        }
        ATTACHED.clear();
    }

    private static final class Rule {
        int maxVerbose = -1;   // level<=X  → intLevel >= X
        int minSevere = -1;    // level>=X  → intLevel <= X
        int exactLevel = -1;   // level=X
        String loggerPrefix;
        Pattern loggerRegex;
        String msgContains;
        Pattern msgRegex;

        boolean isEmpty() {
            return maxVerbose < 0 && minSevere < 0 && exactLevel < 0
                    && loggerPrefix == null && loggerRegex == null
                    && msgContains == null && msgRegex == null;
        }

        boolean matches(LogEvent event) {
            int level = event.getLevel().intLevel();

            if (maxVerbose >= 0 && level < maxVerbose) {
                return false;
            }
            if (minSevere >= 0 && level > minSevere) {
                return false;
            }
            if (exactLevel >= 0 && level != exactLevel) {
                return false;
            }

            String name = event.getLoggerName();
            if (loggerPrefix != null && (name == null || !name.startsWith(loggerPrefix))) {
                return false;
            }
            if (loggerRegex != null && (name == null || !loggerRegex.matcher(name).find())) {
                return false;
            }

            if (msgContains != null || msgRegex != null) {
                String msg = event.getMessage() == null ? null : event.getMessage().getFormattedMessage();
                if (msg == null) {
                    return false;
                }
                if (msgContains != null && !msg.contains(msgContains)) {
                    return false;
                }
                if (msgRegex != null && !msgRegex.matcher(msg).find()) {
                    return false;
                }
            }

            return true;
        }
    }

    private static final String TEMPLATE = """
            # SanrOpt 日志过滤规则
            #
            # 一行一条，条件之间是「并且」关系。以 # 开头是注释。
            # 命中即整条日志不写出（不写文件、不上控制台）。
            #
            # 可用条件：
            #   level<=DEBUG     丢弃 DEBUG 及更啰嗦的日志（TRACE 也会被丢）
            #   level>=WARN      只丢弃 WARN 及更严重的
            #   level=INFO       只丢弃恰好 INFO 的
            #   logger=前缀       logger 名以该前缀开头
            #   logger~正则       logger 名匹配正则
            #   msg=子串         消息包含该子串（下划线会被当作空格）
            #   msg~正则         消息匹配正则（正则里的空格写成 \\s）
            #
            # 改完不用重启：/sanr logfilter reload
            #
            # 示例（去掉行首的 # 才会生效）：
            # drop msg=Timed_out_waiting_for_world_statistics
            # drop logger=me.decce.ixeris level<=DEBUG
            # drop logger~^net\\.minecraft\\.client\\.gui level<=DEBUG
            """;
}
