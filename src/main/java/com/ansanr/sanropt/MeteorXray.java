package com.ansanr.sanropt;

import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Xray;

/**
 * 只在已经确认 Meteor 存在后才会被加载（见 {@link ThirdPartySupport#xrayActive()}）。
 * 放在独立类里，是为了让 mixin 类本身不出现任何 Meteor 类型引用——
 * 否则没装 Meteor 的整合包会因为字段/方法签名解析失败而崩溃。
 */
public final class MeteorXray {

    private static volatile Xray cached;
    private static volatile boolean resolved;

    private MeteorXray() {
    }

    public static boolean isActive() {
        if (!resolved) {
            synchronized (MeteorXray.class) {
                if (!resolved) {
                    cached = Modules.get().get(Xray.class);
                    resolved = true;
                }
            }
        }
        Xray xray = cached;
        return xray != null && xray.isActive();
    }
}
