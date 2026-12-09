package zy.sv;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import zy.sv.network.VeinMineConfigPayload;
import zy.sv.network.VeinMineModePayload;

public class SimpleVeinminer implements ModInitializer {
	public static final String MOD_ID = "simple-veinminer";

	// 这个 logger 用于向控制台和日志文件输出文本。
	// 最佳实践是使用模组 id 作为 logger 名称，
	// 这样就能清楚地知道是哪个模组输出的信息、警告和错误。
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// 读取全局配置；如果 config/simple-veinminer.json 不存在，会自动生成。
		VeinMinerConfig.load();

		// 注册树叶快速腐烂的逐 tick 处理（默认关闭，仅注册回调）。
		FastLeafDecay.init();

		// 每个存档（单机）或服务器启动时重新读取一次全局配置。
		// 配置保存在游戏全局的 config 目录中，不属于任何存档，
		// 因此同一个设置会对所有存档统一生效。
		ServerLifecycleEvents.SERVER_STARTING.register(server -> VeinMinerConfig.load());

		// ------------------------------------------------------------------
		// 网络通信
		// ------------------------------------------------------------------
		// C2S（客户端 -> 服务端）：客户端告诉服务端连锁采集模式是开还是关。
		PayloadTypeRegistry.serverboundPlay().register(VeinMineModePayload.TYPE, VeinMineModePayload.CODEC);
		// 配置同步：两个方向都要注册（C2S 保存修改，S2C 同步当前值）。
		PayloadTypeRegistry.serverboundPlay().register(VeinMineConfigPayload.TYPE, VeinMineConfigPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(VeinMineConfigPayload.TYPE, VeinMineConfigPayload.CODEC);

		// 在服务端保存开关、挖掘模式和准星面的状态。服务端对游戏逻辑拥有权威，
		// 客户端只负责发送玩家的意图。
		ServerPlayNetworking.registerGlobalReceiver(VeinMineModePayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();

			// 把编号还原成方向；-1 表示当前没有瞄准方块。
			Direction face = payload.face() >= 0 && payload.face() < Direction.values().length
					? Direction.values()[payload.face()]
					: null;

			// 确保状态在服务端线程上修改。
			context.server().execute(() -> VeinMinerState.update(player, payload.enabled(),
					VeinMineMode.byId(payload.mode()), face));
		});

		// 客户端在配置界面点击保存后，把新的全局配置发到服务端。
		ServerPlayNetworking.registerGlobalReceiver(VeinMineConfigPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			MinecraftServer server = context.server();

			server.execute(() -> {
				// 只有服主或拥有管理员权限的玩家可以修改全局配置；
				// 其他玩家发来的值会被忽略，并收到服务器当前的值以保持同步。
				boolean allowed = server.isSingleplayerOwner(player.nameAndId())
						|| player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);

				if (!allowed) {
					ServerPlayNetworking.send(player, new VeinMineConfigPayload(
							VeinMinerConfig.getMaxBlocks(),
							VeinMinerConfig.isMergeDrops(),
							VeinMinerConfig.isOutlineEnabled(),
							VeinMinerConfig.getAreaSize(),
							VeinMinerConfig.isFastLeafDecayEnabled(),
							VeinMinerConfig.isAxeStripEnabled()));
					return;
				}

				int applied = VeinMinerConfig.setConfig(payload.maxBlocks(), payload.mergeDrops(),
						payload.outline(), payload.areaSize(), payload.fastLeafDecay(),
						payload.axeStrip());

				// 全局生效：把新配置广播给所有在线玩家，客户端据此更新预览与区域大小。
				VeinMineConfigPayload synced = new VeinMineConfigPayload(
						applied, VeinMinerConfig.isMergeDrops(),
						VeinMinerConfig.isOutlineEnabled(), VeinMinerConfig.getAreaSize(),
						VeinMinerConfig.isFastLeafDecayEnabled(),
						VeinMinerConfig.isAxeStripEnabled());

				for (ServerPlayer target : server.getPlayerList().getPlayers()) {
					if (ServerPlayNetworking.canSend(target, VeinMineConfigPayload.TYPE)) {
						ServerPlayNetworking.send(target, synced);
					}
				}
			});
		});

		// 玩家加入时，把服务器当前配置发给他，让客户端预览与服务端保持一致。
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;

			if (player != null && ServerPlayNetworking.canSend(player, VeinMineConfigPayload.TYPE)) {
				ServerPlayNetworking.send(player, new VeinMineConfigPayload(
						VeinMinerConfig.getMaxBlocks(),
						VeinMinerConfig.isMergeDrops(),
						VeinMinerConfig.isOutlineEnabled(),
						VeinMinerConfig.getAreaSize(),
						VeinMinerConfig.isFastLeafDecayEnabled(),
						VeinMinerConfig.isAxeStripEnabled()));
			}
		});

		// ------------------------------------------------------------------
		// 连锁挖掘触发点
		// ------------------------------------------------------------------
		// 该事件在玩家用自己的左键/挖掘破坏方块之后，于服务端触发。
		// 这正是矿脉应该连锁崩塌的时机，因此第一个方块仍由玩家手动挖掉。
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
			// 只有玩家（而不是假玩家或爆炸）才能触发连锁采集。
			if (!(player instanceof ServerPlayer serverPlayer)) {
				return;
			}

			// 本次操作破坏的原木位置，供树叶快速腐烂使用。
			List<BlockPos> logPositions = new ArrayList<>();

			if (state.is(BlockTags.LOGS)) {
				logPositions.add(pos.immutable());
			}

			// 按住连锁采集键时进行连锁挖掘。
			if (VeinMinerState.isEnabled(serverPlayer)) {
				logPositions.addAll(VeinMinerLogic.mineVein(serverPlayer, pos, state,
						VeinMinerState.getMode(serverPlayer), VeinMinerState.getFace(serverPlayer)));
			}

			// 树叶快速腐烂（默认关闭）：只有破坏的是原木时才触发。
			if (VeinMinerConfig.isFastLeafDecayEnabled() && !logPositions.isEmpty()) {
				FastLeafDecay.decay(serverPlayer.level(), logPositions);
			}
		});

		// ------------------------------------------------------------------
		// 斧头连锁去皮触发点
		// ------------------------------------------------------------------
		// 玩家按住连锁采集键并用斧头右击可去皮方块时，由这里接管这次交互：
		// 起始方块和相连的同种方块会一起被去皮。
		UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
			if (!(level instanceof ServerLevel serverLevel)
					|| !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}

			return VeinStripLogic.tryStrip(serverPlayer, serverLevel, hand, hitResult);
		});

		// ------------------------------------------------------------------
		// 清理
		// ------------------------------------------------------------------
		// 玩家离开服务器时忘记其开关状态，
		// 这样重新加入时总是从干净的初始状态开始。
		ServerPlayConnectionEvents.DISCONNECT.register((listener, server) -> {
			if (listener.player != null) {
				VeinMinerState.clear(listener.player);
			}
		});
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
