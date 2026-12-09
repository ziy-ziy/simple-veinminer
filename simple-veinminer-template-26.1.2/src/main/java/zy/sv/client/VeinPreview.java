package zy.sv.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import zy.sv.VeinBlockGroups;
import zy.sv.VeinMineMode;
import zy.sv.VeinMinerConfig;

/**
 * 客户端的矿脉数量预览。
 *
 * <p>当玩家按住连锁采集键并看向一个方块时，这里会按照当前挖掘模式
 * 统计会被挖掉的方块，用于 HUD 文字和方块描边。它只是一个轻量的
 * 本地估算；真正的连锁挖掘仍由服务端权威执行。</p>
 */
public final class VeinPreview {
	private VeinPreview() {
	}

	/**
	 * 收集当前模式下会被挖掉的方块。
	 *
	 * @param level  客户端世界
	 * @param origin 准星所指的方块
	 * @param mode   当前挖掘模式
	 * @param face   准星所指方块的面
	 * @return 会被挖掉的方块位置（包含 {@code origin} 本身）；
	 *         如果这个方块不能被连锁采集，则返回空列表
	 */
	public static List<BlockPos> collect(ClientLevel level, BlockPos origin, VeinMineMode mode, Direction face) {
		Minecraft client = Minecraft.getInstance();

		if (client.player == null) {
			return List.of();
		}

		BlockState originState = level.getBlockState(origin);

		// 与服务端连锁前相同的基本检查。
		if (originState.isAir() || originState.getDestroySpeed(level, origin) < 0.0F) {
			return List.of();
		}

		ItemStack tool = client.player.getMainHandItem();

		if (!client.player.isCreative()
				&& originState.requiresCorrectToolForDrops()
				&& !tool.isCorrectToolForDrops(originState)) {
			return List.of();
		}

		Block targetBlock = originState.getBlock();

		return switch (mode) {
			case DEFAULT -> collectConnected(level, origin, targetBlock);
			case AREA -> collectArea(level, origin, face);
			case TUNNEL -> collectTunnel(level, origin, face);
		};
	}

	/**
	 * 默认模式：收集与 {@code origin} 相连的矿脉（26 邻域连通）。
	 * 搜索顺序与服务端一致，按曼哈顿距离由近及远；
	 * 草和花被视为同一个分组，可以互相连锁。
	 */
	private static List<BlockPos> collectConnected(ClientLevel level, BlockPos origin, Block targetBlock) {
		Set<BlockPos> seen = new HashSet<>();

		Comparator<BlockPos> nearestFirst = Comparator
				.comparingInt((BlockPos pos) -> manhattanDistance(origin, pos))
				.thenComparingInt(BlockPos::getY)
				.thenComparingInt(BlockPos::getZ)
				.thenComparingInt(BlockPos::getX);
		PriorityQueue<BlockPos> queue = new PriorityQueue<>(nearestFirst);

		// 客户端上这个方块还在，所以从它本身开始搜索。
		BlockPos start = origin.immutable();
		seen.add(start);
		queue.add(start);

		List<BlockPos> vein = new ArrayList<>();
		// 上限来自全局配置（包含准星所指的方块）。
		int maxTotalBlocks = VeinMinerConfig.getMaxBlocks();

		while (!queue.isEmpty() && vein.size() < maxTotalBlocks) {
			BlockPos pos = queue.poll();

			if (!level.isLoaded(pos)) {
				continue;
			}

			BlockState state = level.getBlockState(pos);

			if (state.isAir() || !VeinBlockGroups.isSameGroup(targetBlock, state.getBlock())) {
				continue;
			}

			vein.add(pos);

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

		return vein;
	}

	/**
	 * 区域模式：与准星所指的面平行的一层 N×N 方块（N 可在配置界面选择 3/6/9）。
	 * 与服务端一致，范围内的所有方块都会被挖掉，并且包含起始方块本身。
	 */
	private static List<BlockPos> collectArea(ClientLevel level, BlockPos origin, Direction face) {
		int maxTotalBlocks = VeinMinerConfig.getMaxBlocks();
		int size = VeinMinerConfig.getAreaSize();
		int start = -(size / 2);
		int end = start + size - 1;
		List<BlockPos> result = new ArrayList<>(Math.min(size * size, maxTotalBlocks));

		// 面法线的轴决定平面：另外两条轴构成 N×N 平面。
		Direction.Axis axis = face.getAxis();

		for (int a = start; a <= end; a++) {
			for (int b = start; b <= end; b++) {
				if (result.size() >= maxTotalBlocks) {
					return result;
				}

				BlockPos pos = switch (axis) {
					case X -> origin.offset(0, a, b);
					case Y -> origin.offset(a, 0, b);
					case Z -> origin.offset(a, b, 0);
				};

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
	 * 直线模式（1xN）：从准星所指的面沿法线向内的一条直线。
	 * 与服务端一致，范围内的所有方块都会被挖掉；空气、液体和
	 * 不可破坏的方块跳过并继续向内，总数不超过配置上限。
	 */
	private static List<BlockPos> collectTunnel(ClientLevel level, BlockPos origin, Direction face) {
		int maxTotalBlocks = VeinMinerConfig.getMaxBlocks();
		List<BlockPos> result = new ArrayList<>(maxTotalBlocks);
		result.add(origin.immutable());

		Direction direction = face.getOpposite();
		BlockPos pos = origin;

		for (int i = 0; i < maxTotalBlocks - 1; i++) {
			pos = pos.relative(direction);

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
