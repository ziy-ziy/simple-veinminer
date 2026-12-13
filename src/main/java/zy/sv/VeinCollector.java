package zy.sv;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 客户端预览与服务端连锁共用的方块收集逻辑。
 *
 * <p>两端必须收集到相同的方块，否则 HUD 上的预览数量会和实际连锁结果不一致。
 * 唯一的区别是起始方块：客户端上它还在世界里，会计入预览；服务端上它已经被
 * 玩家手动挖掉，不再计入。</p>
 */
public final class VeinCollector {
	private VeinCollector() {
	}

	/**
	 * 按当前配置和挖掘模式收集需要连锁挖掉的方块。
	 *
	 * @param level         客户端或服务端世界
	 * @param origin        准星所指的方块
	 * @param targetBlock   起始方块的种类（服务端使用被挖掉之前的状态）
	 * @param face          准星所指方块的面，决定区域和直线模式的方向
	 * @param mode          当前挖掘模式
	 * @param includeOrigin 是否把起始方块本身计入结果（客户端预览为 true）
	 * @return 需要连锁挖掉的方块；数量上限来自配置中的“最多连锁方块数量”
	 */
	public static List<BlockPos> collect(Level level, BlockPos origin, Block targetBlock,
			Direction face, VeinMineMode mode, boolean includeOrigin) {
		// 玩家手动挖掉的起始方块也占用一个名额。
		int maxResults = Math.max(0, VeinMinerConfig.getMaxBlocks() - (includeOrigin ? 0 : 1));

		return switch (mode) {
			case DEFAULT -> collectConnected(level, origin, targetBlock, maxResults, includeOrigin);
			case AREA -> collectArea(level, origin, face, maxResults, includeOrigin);
			case TUNNEL -> collectTunnel(level, origin, face, maxResults, includeOrigin);
		};
	}

	/**
	 * 默认模式：收集与 {@code origin} 相连的同组方块（26 邻域连通）。
	 *
	 * <p>搜索使用优先队列，按到起始方块的曼哈顿距离（|dx|+|dy|+|dz|）由近及远
	 * 处理方块，因此挖出来的空间会呈菱形（八面体）向外扩展，而不是按切比雪夫
	 * 距离扩展出的立方体。</p>
	 */
	private static List<BlockPos> collectConnected(Level level, BlockPos origin, Block targetBlock,
			int maxResults, boolean includeOrigin) {
		List<BlockPos> result = new ArrayList<>();

		if (maxResults <= 0) {
			return result;
		}

		Set<BlockPos> seen = new HashSet<>();
		Comparator<BlockPos> nearestFirst = Comparator
				.comparingInt((BlockPos pos) -> manhattanDistance(origin, pos))
				.thenComparingInt(BlockPos::getY)
				.thenComparingInt(BlockPos::getZ)
				.thenComparingInt(BlockPos::getX);
		PriorityQueue<BlockPos> queue = new PriorityQueue<>(nearestFirst);

		// 以起始方块及其 26 个邻居作为搜索起点：客户端上起始方块本身会被计入，
		// 服务端上它已经是空气，会被跳过。
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					BlockPos neighbor = origin.offset(dx, dy, dz);

					if (seen.add(neighbor)) {
						queue.add(neighbor);
					}
				}
			}
		}

		while (!queue.isEmpty() && result.size() < maxResults) {
			BlockPos pos = queue.poll();

			// 服务端的起始方块已经算在玩家的那一次手动挖掘里，不重复计数。
			if (!includeOrigin && pos.equals(origin)) {
				continue;
			}

			if (!level.isLoaded(pos)) {
				continue;
			}

			BlockState state = level.getBlockState(pos);

			if (state.isAir() || !VeinBlockGroups.isSameGroup(targetBlock, state.getBlock())) {
				continue;
			}

			result.add(pos);

			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dz = -1; dz <= 1; dz++) {
						if (dx == 0 && dy == 0 && dz == 0) {
							continue;
						}

						BlockPos neighbor = pos.offset(dx, dy, dz);

						if (seen.add(neighbor)) {
							queue.add(neighbor);
						}
					}
				}
			}
		}

		return result;
	}

	/**
	 * 区域模式：挖掉与准星所指的面平行的一层 N×N 方块。
	 *
	 * <p>范围内除空气、液体和不可破坏方块以外的方块都会被挖掉（不论种类）。</p>
	 */
	private static List<BlockPos> collectArea(Level level, BlockPos origin, Direction face,
			int maxResults, boolean includeOrigin) {
		List<BlockPos> result = new ArrayList<>();

		if (maxResults <= 0) {
			return result;
		}

		if (includeOrigin) {
			result.add(origin);
		}

		int size = VeinMinerConfig.getAreaSize();
		int start = -(size / 2);
		int end = start + size - 1;
		Direction.Axis axis = face.getAxis();

		for (int a = start; a <= end; a++) {
			for (int b = start; b <= end; b++) {
				if (result.size() >= maxResults) {
					return result;
				}

				BlockPos pos = switch (axis) {
					case X -> origin.offset(0, a, b);
					case Y -> origin.offset(a, 0, b);
					case Z -> origin.offset(a, b, 0);
				};

				// 起始方块已单独处理。
				if (pos.equals(origin)) {
					continue;
				}

				if (!level.isLoaded(pos)) {
					continue;
				}

				BlockState state = level.getBlockState(pos);

				// 所有方块都挖：只跳过空气、液体和不可破坏的方块。
				if (state.isAir() || state.liquid()
						|| state.getDestroySpeed(level, pos) < 0.0F) {
					continue;
				}

				result.add(pos);
			}
		}

		return result;
	}

	/**
	 * 直线模式（1xN）：从准星所指的面沿法线向内挖一条直线。
	 *
	 * <p>空气、液体和不可破坏的方块直接跳过并继续向内；直线长度
	 * （包含手动挖掉的起始方块）不超过配置上限。</p>
	 */
	private static List<BlockPos> collectTunnel(Level level, BlockPos origin, Direction face,
			int maxResults, boolean includeOrigin) {
		List<BlockPos> result = new ArrayList<>();

		if (maxResults <= 0) {
			return result;
		}

		if (includeOrigin) {
			result.add(origin);
		}

		// 直线最多推进“总数上限 - 起始方块”次。
		int steps = maxResults - (includeOrigin ? 1 : 0);
		Direction direction = face.getOpposite();
		BlockPos pos = origin;

		for (int i = 0; i < steps; i++) {
			pos = pos.relative(direction);

			// 不强制加载区块；未加载的位置无法判断，直接停止。
			if (!level.isLoaded(pos)) {
				break;
			}

			BlockState state = level.getBlockState(pos);

			// 空气、液体和不可破坏的方块无法挖掉，跳过它们继续前进。
			if (state.isAir() || state.liquid()
					|| state.getDestroySpeed(level, pos) < 0.0F) {
				continue;
			}

			result.add(pos);
		}

		return result;
	}

	/** 两个方块位置之间的曼哈顿距离（|dx| + |dy| + |dz|）。 */
	private static int manhattanDistance(BlockPos from, BlockPos to) {
		return Math.abs(to.getX() - from.getX())
				+ Math.abs(to.getY() - from.getY())
				+ Math.abs(to.getZ() - from.getZ());
	}
}
