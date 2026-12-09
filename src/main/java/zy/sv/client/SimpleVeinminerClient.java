package zy.sv.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import org.lwjgl.glfw.GLFW;

import zy.sv.SimpleVeinminer;
import zy.sv.VeinMineMode;
import zy.sv.VeinMinerConfig;
import zy.sv.network.VeinMineConfigPayload;
import zy.sv.network.VeinMineModePayload;

public class SimpleVeinminerClient implements ClientModInitializer {
	/** 独立的按键分类，在“控制”界面中显示为“简单连锁采集”。 */
	public static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(SimpleVeinminer.id("main"));

	/** “~”（反引号）键，可以在原版“控制”界面中重新绑定。 */
	public static final KeyMapping VEIN_MINE_KEY = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.simple-veinminer.veinmine", InputConstants.Type.KEYSYM,
					GLFW.GLFW_KEY_GRAVE_ACCENT, CATEGORY));

	/**
	 * 上一次发送给服务端的状态。连锁采集只在按住按键时生效，
	 * 因此每次按下/松开、切换模式或准星面发生变化时都会同步一次。
	 */
	private static boolean veinMineActive;

	/** 当前挖掘模式；按住按键时用鼠标滚轮切换。 */
	private static VeinMineMode mineMode = VeinMineMode.DEFAULT;

	/** 上一次同步给服务端的模式编号。 */
	private static int sentMode = -1;

	/** 上一次同步给服务端的面编号；-1 表示没有瞄准方块。 */
	private static int sentFace = -2;

	/** 指令请求打开配置界面后置为 true，在下一个客户端 tick 真正打开。 */
	private static boolean openConfigNextTick;

	@Override
	public void onInitializeClient() {
		// 读取全局配置（与服务端共用 config/simple-veinminer.json）。
		VeinMinerConfig.load();

		// 注册 /veinminer 指令：打开配置界面。
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			Command<FabricClientCommandSource> openConfig = context -> {
				// 延迟到下一个客户端 tick 打开：执行指令后聊天界面会先关闭，
				// 若立即打开，配置界面会被关闭聊天界面的流程覆盖。
				openConfigNextTick = true;
				return 1;
			};

			dispatcher.register(ClientCommands.literal("veinminer")
					.executes(openConfig)
					.then(ClientCommands.literal("config").executes(openConfig)));
		});

		// 服务端同步当前配置（玩家加入或配置被修改后），更新本地预览与区域大小判断。
		ClientPlayNetworking.registerGlobalReceiver(VeinMineConfigPayload.TYPE, (payload, context) ->
				context.client().execute(() -> VeinMinerConfig.applySyncedConfig(
						payload.maxBlocks(), payload.mergeDrops(), payload.outline(),
						payload.areaSize(), payload.fastLeafDecay(), payload.axeStrip())));

		// 在准星正下方绘制方块计数。把它挂在准星之后，
		// 就会继承原版 HUD 的可见性规则（例如按 F1 隐藏）。
		HudElementRegistry.attachElementAfter(
				VanillaHudElements.CROSSHAIR,
				SimpleVeinminer.id("veinmine_count"),
				new VeinMineHud());

		// 按住按键瞄准方块时，给会被连锁挖掉的方块绘制描边。
		VeinOutline.register();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			// 打开指令请求的配置界面。
			if (openConfigNextTick) {
				openConfigNextTick = false;
				client.setScreen(new VeinMinerConfigScreen());
			}

			// “按住才生效”：每个 tick 直接读取按键状态，而不是用
			// consumeClick()，这样一松开按键就立刻失效。
			boolean pressed = client.player != null && client.level != null && VEIN_MINE_KEY.isDown();

			// 准星所指方块的面决定区域和直线模式的挖掘方向。
			Direction face = null;

			if (pressed
					&& client.hitResult instanceof BlockHitResult hit
					&& hit.getType() == HitResult.Type.BLOCK) {
				face = hit.getDirection();
			}

			int faceId = face == null ? VeinMineModePayload.NO_FACE : face.ordinal();

			// 只在开关、模式或准星面真正变化时发送，而不是每个 tick 都发。
			if (ClientPlayNetworking.canSend(VeinMineModePayload.TYPE)
					&& (pressed != veinMineActive
							|| mineMode.getId() != sentMode
							|| faceId != sentFace)) {
				veinMineActive = pressed;
				sentMode = mineMode.getId();
				sentFace = faceId;
				ClientPlayNetworking.send(new VeinMineModePayload(pressed, sentMode, faceId));
			}

			// 按住按键期间刷新“可挖掘 X 个方块”的预览。
			updatePreview(client, pressed);
		});

		// 玩家断线时服务端会清除状态；客户端镜像也要重置，
		// 这样下次进入服务器时按键是从“未按下”开始的。
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			veinMineActive = false;
			openConfigNextTick = false;
			mineMode = VeinMineMode.DEFAULT;
			sentMode = -1;
			sentFace = -2;
		});
	}

	/**
	 * 由鼠标滚轮 mixin 调用。
	 *
	 * <p>按住连锁采集键且没有打开任何界面时，滚动滚轮循环切换挖掘模式，
	 * 并取消原版滚轮（避免切换物品栏）。</p>
	 *
	 * @param yOffset 滚轮偏移量：正数向上滚，负数向下滚
	 * @return true 表示已经处理并应取消原版滚轮
	 */
	public static boolean handleMouseScroll(double yOffset) {
		Minecraft client = Minecraft.getInstance();

		if (yOffset == 0.0
				|| client.screen != null
				|| client.player == null
				|| client.level == null
				|| !VEIN_MINE_KEY.isDown()) {
			return false;
		}

		// 向上滚切换到下一个模式，向下滚切换到上一个。
		mineMode = yOffset > 0.0 ? mineMode.next() : mineMode.previous();
		return true;
	}

	/** @return 客户端当前选择的挖掘模式 */
	public static VeinMineMode getMineMode() {
		return mineMode;
	}

	/**
	 * 按住按键期间更新准星下方显示的实时预览。
	 * 计数只是根据客户端已加载区块估算出来的结果。
	 */
	private static void updatePreview(Minecraft client, boolean holding) {
		if (!holding
				|| client.player == null
				|| client.level == null
				// 服务器没有安装本模组时不显示预览。
				|| !ClientPlayNetworking.canSend(VeinMineModePayload.TYPE)
				|| !(client.hitResult instanceof BlockHitResult hit)
				|| hit.getType() != HitResult.Type.BLOCK) {
			VeinMineHud.clearPreview();
			VeinOutline.clear();
			return;
		}

		var positions = VeinPreview.collect(client.level, hit.getBlockPos(), mineMode, hit.getDirection());
		VeinMineHud.setPreview(positions.size());
		VeinOutline.setPositions(positions);
	}
}
