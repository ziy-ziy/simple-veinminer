package zy.sv;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * 模组的服务端状态。
 *
 * <p>这里的所有内容都只在服务端线程上访问：Minecraft 的服务端逻辑是
 * 单线程运行的，因此普通的 {@link HashMap} 就足够了。</p>
 *
 * <p>每个玩家会保存三项信息：是否按住连锁采集键、当前挖掘模式、
 * 以及准星所指方块的面的方向（用于决定区域和直线模式的朝向）。</p>
 */
public final class VeinMinerState {
	/** 每个玩家 UUID 对应的状态。 */
	private static final Map<UUID, PlayerState> PLAYERS = new HashMap<>();

	/**
	 * 重入保护标记。
	 *
	 * <p>连锁采集通过调用原版挖掘流程来破坏方块，而这会再次触发
	 * {@code PlayerBlockBreakEvents.AFTER}。当该标记为 true 时，
	 * 事件处理器会忽略这些递归产生的破坏，避免连锁对每个方块都重新开始。</p>
	 */
	private static boolean chainMining;

	private VeinMinerState() {
	}

	/**
	 * 更新玩家的状态。
	 *
	 * @param enabled 是否按住连锁采集键
	 * @param mode    当前挖掘模式
	 * @param face    准星所指方块的面；没有瞄准方块时为 {@code null}
	 */
	public static void update(ServerPlayer player, boolean enabled, VeinMineMode mode, Direction face) {
		PlayerState state = PLAYERS.computeIfAbsent(player.getUUID(), uuid -> new PlayerState());
		state.enabled = enabled;
		state.mode = mode;
		state.face = face;
	}

	/** @return 如果该玩家已开启连锁采集模式则返回 true */
	public static boolean isEnabled(ServerPlayer player) {
		PlayerState state = PLAYERS.get(player.getUUID());
		return state != null && state.enabled;
	}

	/** @return 该玩家当前选择的挖掘模式；没有记录时返回默认模式 */
	public static VeinMineMode getMode(ServerPlayer player) {
		PlayerState state = PLAYERS.get(player.getUUID());
		return state == null ? VeinMineMode.DEFAULT : state.mode;
	}

	/** @return 该玩家准星所指方块的面；没有记录时返回 {@code null} */
	public static Direction getFace(ServerPlayer player) {
		PlayerState state = PLAYERS.get(player.getUUID());
		return state == null ? null : state.face;
	}

	/** 忘记玩家的状态（玩家断线时调用）。 */
	public static void clear(ServerPlayer player) {
		PLAYERS.remove(player.getUUID());
	}

	public static boolean isChainMining() {
		return chainMining;
	}

	public static void setChainMining(boolean value) {
		chainMining = value;
	}

	/** 单个玩家的服务端状态。 */
	private static final class PlayerState {
		private boolean enabled;
		private VeinMineMode mode = VeinMineMode.DEFAULT;
		private Direction face;
	}
}
