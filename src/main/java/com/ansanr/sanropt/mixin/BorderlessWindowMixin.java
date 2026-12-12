package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.BorderlessSupport;
import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 从 Chloride BorderlessMixin 原样移植的 GLFW 窗口模式改写。 */
@Mixin(Window.class)
public abstract class BorderlessWindowMixin {

    @Redirect(method = "setMode",
            at = @At(value = "INVOKE", remap = false,
                    target = "Lorg/lwjgl/glfw/GLFW;glfwSetWindowMonitor(JJIIIII)V"))
    private void sanropt$borderlessSetMonitor(
            long window, long monitor, int xpos, int ypos, int width, int height, int refreshRate) {
        if (!BorderlessSupport.enabled()) {
            GLFW.glfwSetWindowMonitor(window, monitor, xpos, ypos, width, height, refreshRate);
            return;
        }
        boolean wasBorderless = BorderlessSupport.previousMode.isBorderless();
        boolean targetBorderless = BorderlessSupport.configuredBorderless() && monitor != 0L;
        if (!targetBorderless) {
            if (wasBorderless && monitor != 0L) {
                GLFW.glfwSetWindowMonitor(window, 0L, xpos, ypos, Math.max(1, width - 1), Math.max(1, height - 1), -1);
            }
            GLFW.glfwSetWindowMonitor(window, monitor, xpos, ypos, width, height, refreshRate);
            GLFW.glfwSetWindowAttrib(window, 131077, 1);
        } else {
            GLFW.glfwSetWindowAttrib(window, 131077, 0);
            int realX = xpos;
            int realY = ypos;
            if (monitor != 0L) {
                int[] mx = new int[1];
                int[] my = new int[1];
                GLFW.glfwGetMonitorPos(monitor, mx, my);
                realX = mx[0];
                realY = my[0];
            }
            SanrOptConfig config = SanrOptRuntime.config();
            int realHeight = config != null && !config.borderlessHeightFix ? height : height + 1;
            GLFW.glfwSetWindowMonitor(window, 0L, realX, realY, width, realHeight, -1);
            GLFW.glfwSetWindowSizeLimits(window, -1, -1, -1, -1);
        }
    }

    @Redirect(method = "setMode",
            at = @At(value = "INVOKE", remap = false,
                    target = "Lorg/lwjgl/glfw/GLFW;glfwGetWindowMonitor(J)J"))
    private long sanropt$borderlessGetMonitor(long window) {
        if (BorderlessSupport.enabled() && BorderlessSupport.previousMode.isBorderless()) {
            return 1L;
        }
        return GLFW.glfwGetWindowMonitor(window);
    }
}
