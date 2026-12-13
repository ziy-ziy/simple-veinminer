package zy.sv;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 树叶快速腐烂。
 *
 * <p>破坏原木后检查紧挨着原木的树叶：如果一整块相连的树叶周围
 * 已经没有任何原木支撑，就让它们按照原版自然腐烂的规则逐片掉落
 * （可能是树苗、木棍等），而不是靠随机刻慢慢等待。</p>
 *
 * <p>腐烂并不是瞬间完成：离原木越远的树叶等待越久，整片树冠会在
 * 一两秒内由内向外依次消失，看起来就像原版腐烂被加速了一样。</p>
 *
 * <p>玩家放置的、带有 persistent 标记的树叶永远不会腐烂。</p>
 */
public final class FastLeafDecay {
	/** 单个树叶连通块的最大方块数；超过后保守地视为仍有支撑，避免误删大片区域。 */
	private static final int MAX_CLUSTER_SIZE = 4096;
	/** 起始树叶的基础等待刻数。 */
	private static final int BASE_DELAY = 4;
	/** 树叶每远离起始树叶一格，额外等待的刻数。 */
	private static final int DELAY_PER_DEPTH = 3;
	/** 单片树叶的最长等待刻数，避免超大树冠腐烂得太久。 */
	private static final int MAX_DELAY = 80;

	/** 等待腐烂的树叶。由服务端每个 tick 检查一次，到时间后执行。 */
	private static final List<PendingDecay> PENDING = new ArrayList<>();

	private FastLeafDecay() {
	}

	/** 注册服务端 tick 回调；由 {@link SimpleVeinminer} 在初始化时调用一次。 */
	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(FastLeafDecay::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(FastLeafDecay::clear);
	}

	/**
	 * 处理一次原木破坏。
	 *
	 * @param level        所在服务器世界
	 * @param logPositions 本次破坏掉的原木位置（包含玩家手动挖掉的那个）
	 */
	public static void decay(ServerLevel level, List<BlockPos> logPositions) {
		// 已经检查过的树叶位置，避免同一个连通块被多个原木重复处理。
		Set<Long> checked = new HashSet<>();

		for (BlockPos logPos : logPositions) {
			for (Direction direction : Direction.values()) {
				BlockPos start = logPos.relative(direction);

				if (!level.isLoaded(start) || checked.contains(start.asLong())) {
					continue;
				}

				BlockState state = level.getBlockState(start);

				if (!isDecayableLeaf(state)) {
					continue;
				}

				Cluster cluster = collectCluster(level, start, checked);

				// 没有任何原木支撑的树叶会依次腐烂。
				if (!cluster.supported) {
					scheduleDecay(level, cluster.leaves);
				}
			}
		}
	}

	/**
	 * 为整块树叶安排腐烂时间。
	 *
	 * <p>每一片树叶都会在指定的服务端 tick 被处理；延迟由它到起始树叶的
	 * 距离决定，因此腐烂会从原木断口处向外一层层扩散。</p>
	 */
	private static void scheduleDecay(ServerLevel level, List<LeafNode> leaves) {
		int now = level.getServer().getTickCount();

		for (LeafNode leaf : leaves) {
			int delay = Math.min(MAX_DELAY, BASE_DELAY + leaf.depth() * DELAY_PER_DEPTH)
					+ level.getRandom().nextInt(3);
			PENDING.add(new PendingDecay(level, leaf.pos(), now + delay));
		}
	}

	/** 服务端每个 tick 处理到期的树叶。 */
	private static void tick(MinecraftServer server) {
		if (PENDING.isEmpty()) {
			return;
		}

		int now = server.getTickCount();
		Iterator<PendingDecay> iterator = PENDING.iterator();

		while (iterator.hasNext()) {
			PendingDecay pending = iterator.next();

			if (pending.level().getServer() != server || now < pending.tick()) {
				continue;
			}

			iterator.remove();
			decayLeaf(pending.level(), pending.pos());
		}
	}

	/** 服务器停止时丢弃队列，避免持有旧世界的引用。 */
	private static void clear(MinecraftServer server) {
		PENDING.clear();
	}

	/**
	 * 让单片树叶腐烂：执行与原版 {@code LeavesBlock.randomTick} 相同的
	 * 掉落与移除流程。
	 *
	 * <p>执行前重新检查一次：如果位置已经不再是可腐烂的树叶，
	 * 或者旁边又被放回了原木，就跳过它。</p>
	 */
	private static void decayLeaf(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return;
		}

		BlockState state = level.getBlockState(pos);

		if (!isDecayableLeaf(state)) {
			return;
		}

		for (Direction direction : Direction.values()) {
			if (level.getBlockState(pos.relative(direction)).is(BlockTags.LOGS)) {
				return;
			}
		}

		Block.dropResources(state, level, pos);
		level.removeBlock(pos, false);
	}

	/**
	 * 从起始树叶出发，按广度优先顺序收集整块相连的树叶，
	 * 并检查它是否仍挨着原木。
	 *
	 * @return 收集结果；{@code supported} 为 true 时不应腐烂
	 */
	private static Cluster collectCluster(ServerLevel level, BlockPos start, Set<Long> checked) {
		if (!checked.add(start.asLong())) {
			return new Cluster(true, List.of());
		}

		boolean supported = false;
		List<LeafNode> leaves = new ArrayList<>();
		ArrayDeque<LeafNode> queue = new ArrayDeque<>();
		queue.add(new LeafNode(start, 0));

		while (!queue.isEmpty()) {
			if (leaves.size() >= MAX_CLUSTER_SIZE) {
				return new Cluster(true, leaves);
			}

			LeafNode node = queue.poll();
			leaves.add(node);

			for (Direction direction : Direction.values()) {
				BlockPos neighbor = node.pos().relative(direction);

				if (!level.isLoaded(neighbor)) {
					// 未加载的区域里可能还有支撑的原木，保守地视为仍然有支撑，
					// 避免在区块边界误删整片树冠。
					supported = true;
					continue;
				}

				BlockState state = level.getBlockState(neighbor);

				if (state.is(BlockTags.LOGS)) {
					supported = true;
				} else if (isDecayableLeaf(state) && checked.add(neighbor.asLong())) {
					queue.add(new LeafNode(neighbor, node.depth() + 1));
				}
			}
		}

		return new Cluster(supported, leaves);
	}

	/** 可腐烂的树叶：在 #minecraft:leaves 标签中，且不是玩家放置的持久树叶。 */
	private static boolean isDecayableLeaf(BlockState state) {
		return state.is(BlockTags.LEAVES)
				&& !state.getOptionalValue(LeavesBlock.PERSISTENT).orElse(false);
	}

	/** 树叶连通块及其检查结果。 */
	private record Cluster(boolean supported, List<LeafNode> leaves) {
	}

	/** 一片树叶及其到起始树叶的层数，用于决定腐烂顺序。 */
	private record LeafNode(BlockPos pos, int depth) {
	}

	/** 等待腐烂的一片树叶。 */
	private record PendingDecay(ServerLevel level, BlockPos pos, int tick) {
	}
}
