package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.google.common.net.InetAddresses;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * 跳过「纯 IP 地址」的反向 DNS 查询（对标 Fast IP Ping）。
 *
 * 背景：Java 的 InetAddress.getHostName() 在 hostName 为 null 时会做反向 DNS 查询。
 * 通过 getByName("192.168.2.10") 得到的 InetAddress 的 hostName 正是 null，
 * 而局域网 IP 通常没有 PTR 记录，这一查就要 1~5 秒。
 *
 * 做法：拿 getByName 的结果重建一个 InetAddress：
 *   InetAddress.getByAddress(原始IP字符串, 原始字节)
 * 这样 hostName 字段直接就是 IP 本身，后续 getHostName() 不会再去查 DNS。
 *
 * 影响面：服务器列表的 ping、以及连接服务器的握手阶段。
 * 只对「字面 IP」生效；域名地址（example.com）完全不受影响。
 */
@Mixin(targets = "net.minecraft.client.multiplayer.resolver.ServerAddressResolver", remap = false)
public abstract class FastIpPingMixin {

    @ModifyVariable(
            method = "lambda$static$0",
            at = @At(
                    value = "INVOKE_ASSIGN",
                    target = "Ljava/net/InetAddress;getByName(Ljava/lang/String;)Ljava/net/InetAddress;",
                    shift = At.Shift.AFTER
            ),
            require = 0
    )
    private static InetAddress sanropt$skipReverseLookup(InetAddress resolved, ServerAddress address)
            throws UnknownHostException {
        SanrOptConfig cfg = SanrOptRuntime.config();
        if (cfg == null || !cfg.enabled || !cfg.fastIpPing || resolved == null || address == null) {
            return resolved;
        }

        String host = address.getHost();
        if (host == null || !InetAddresses.isInetAddress(host)) {
            // 域名地址：保持原样，仍走正常 DNS
            return resolved;
        }

        byte[] raw = resolved.getAddress();
        if (raw == null) {
            return resolved;
        }

        // host 传原始 IP 字符串 → hostName 字段被直接填成 IP，getHostName() 不再反查
        return InetAddress.getByAddress(resolved.getHostAddress(), raw);
    }
}
