package com.ansanr.sanropt;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu 入口：在「模组」列表里给 SanrOpt 加一个配置按钮。
 * <p>
 * modmenu 是可选依赖，只有装了 Mod Menu 时 Fabric 才会加载这个入口点，
 * 没装时本类不会被触碰，mod 本体照常工作。
 */
public final class SanrOptModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SanrOptConfigScreen::new;
    }
}
