package zy.sv.mixin;

import net.minecraft.client.MouseHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import zy.sv.client.SimpleVeinminerClient;

/**
 * 拦截鼠标滚轮事件。
 *
 * <p>按住连锁采集键时，滚轮用来循环切换挖掘模式，
 * 此时取消原版处理，避免同时切换物品栏。未按住按键时保持原版行为。</p>
 */
@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void simpleVeinminer$switchMode(long window, double xOffset, double yOffset, CallbackInfo ci) {
		if (SimpleVeinminerClient.handleMouseScroll(yOffset)) {
			ci.cancel();
		}
	}
}
