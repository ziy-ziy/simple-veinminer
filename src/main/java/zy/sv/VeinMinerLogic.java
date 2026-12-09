package zy.sv;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端连锁采集逻辑。
 *
 * <p>连锁采集由玩家在开启模式后手动挖掉一个方块触发。此时起始方块已经消失，
 * 因此从它周围开始搜索同种方块，并用与原版左键挖掘相同的流程把它们全部挖掉。</p>
 */
public final class VeinMinerLogic {
	private VeinMinerLogic() {
	}

	/**
	 * 连锁挖掘与玩家刚刚手动挖掉的方块相连的矿脉。
	 *
	 * @param player      挖掉方块的玩家
	 * @param origin      已经被挖掉的方块位置（现在为空气）
	 * @param brokenState 该方块<strong>被挖掉之前</strong>的状态，用作连锁时筛选方块类型的依据
	 * @param mode        当前挖掘模式
	 * @param face        准星所指方块的面；为 {@code null} 时根据玩家位置估算
	 * @return 额外连锁挖掉的原木位置（供树叶快速腐烂使用）；没有则返回空列表
	 */
	public static List<BlockPos> mineVein(ServerPlayer player, BlockPos origin, BlockState brokenState,
			VeinMineMode mode, Direction face) {
		List<BlockPos> minedLogs = new ArrayList<>();

		// 已经在连锁过程中？说明这次破坏来自我们自己的连锁挖掘，
		// 不能再触发新的连锁（见 VeinMinerState#chainMining）。
		if (VeinMinerState.isChainMining()) {
			return minedLogs;
		}

		ServerLevel level = player.level();
		Block targetBlock = brokenState.getBlock();

		// 安全判断：空气无矿脉可言。
		if (brokenState.isAir()) {
			return minedLogs;
		}

		// 客户端会同步准星所指的面；万一没有收到，就按玩家的相对位置估算一个。
		Direction aimedFace = face != null ? face : faceTowardPlayer(player, origin);

		List<BlockPos> vein = collectVein(level, origin, targetBlock, mode, aimedFace);
		if (vein.isEmpty()) {
			return minedLogs;
		}

		ItemStack tool = player.getMainHandItem();
		boolean hadTool = !tool.isEmpty();

		// 在我们自己挖矿期间，屏蔽所有递归产生的破坏事件。
		VeinMinerState.setChainMining(true);

		try {
			for (BlockPos pos : vein) {
				BlockState state = level.getBlockState(pos);

				// 再次检查：从收集矿脉到真正挖掘之间，
				// 邻居更新或其他玩家可能已经改变了这个方块。
				// 默认模式只挖同种（或同分组）方块；区域/直线模式挖范围内的所有方块。
				if (!isMineableTarget(state, targetBlock, mode)) {
					continue;
				}

				// 调用原版挖掘流程：处理掉落物（含时运/精准采集）、
				// 工具耐久、创造模式、出生点保护和方块实体等。
				if (player.gameMode.destroyBlock(pos)) {
					if (state.is(BlockTags.LOGS)) {
						minedLogs.add(pos);
					}

					// 工具在连锁过程中损坏时停止。
					if (hadTool && player.getMainHandItem().isEmpty()) {
						break;
					}
				}
			}
		} finally {
			VeinMinerState.setChainMining(false);
		}

		// 配置开启时，把本次操作产生的掉落物与经验球合并。
		if (VeinMinerConfig.isMergeDrops()) {
			mergeDrops(level, origin, vein);
		}

		return minedLogs;
	}

	/**
	 * 判断收集到的方块现在是否仍适合挖掉。
	 *
	 * <p>默认模式只挖与起始方块相同的方块；区域和直线模式会挖掉
	 * 范围内的所有方块（空气、液体和不可破坏的方块仍然跳过）。</p>
	 */
	private static boolean isMineableTarget(BlockState state, Block targetBlock, VeinMineMode mode) {
		if (state.isAir() || state.liquid()) {
			return false;
		}

		return mode != VeinMineMode.DEFAULT || VeinBlockGroups.isSameGroup(targetBlock, state.getBlock());
	}

	/**
	 * 合并本次连锁产生的掉落物和经验球。
	 *
	 * <p>只处理刚刚生成（{@code tickCount} 很小）且位于矿脉附近的实体，
	 * 避免把附近早就存在的掉落物也合并进来。</p>
	 */
	private static void mergeDrops(ServerLevel level, BlockPos origin, List<BlockPos> vein) {
		AABB area = areaAround(origin, vein);

		List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, area,
				entity -> entity.isAlive()
						&& entity.tickCount <= 1
						&& !entity.getItem().isEmpty());
		mergeItems(level, origin, items);

		List<ExperienceOrb> orbs = level.getEntitiesOfClass(ExperienceOrb.class, area,
				entity -> entity.isAlive() && entity.tickCount <= 1);
		mergeExperience(level, origin, orbs);
	}

	/** 计算覆盖起始方块与整条矿脉、向外扩展 1 格的区域。 */
	private static AABB areaAround(BlockPos origin, List<BlockPos> positions) {
		int minX = origin.getX();
		int minY = origin.getY();
		int minZ = origin.getZ();
		int maxX = minX;
		int maxY = minY;
		int maxZ = minZ;

		for (BlockPos pos : positions) {
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX());
			maxY = Math.max(maxY, pos.getY());
			maxZ = Math.max(maxZ, pos.getZ());
		}

		return new AABB(minX - 1.0, minY - 1.0, minZ - 1.0,
				maxX + 2.0, maxY + 2.0, maxZ + 2.0);
	}

	/** 按物品种类与组件合并掉落物，并统一生成在起始方块处。 */
	private static void mergeItems(ServerLevel level, BlockPos origin, List<ItemEntity> entities) {
		List<ItemStack> prototypes = new ArrayList<>();
		List<List<ItemEntity>> groups = new ArrayList<>();

		for (ItemEntity entity : entities) {
			ItemStack stack = entity.getItem();
			int group = -1;

			for (int i = 0; i < prototypes.size(); i++) {
				if (ItemStack.isSameItemSameComponents(prototypes.get(i), stack)) {
					group = i;
					break;
				}
			}

			if (group < 0) {
				prototypes.add(stack.copy());
				groups.add(new ArrayList<>());
				group = prototypes.size() - 1;
			}

			groups.get(group).add(entity);
		}

		for (int i = 0; i < prototypes.size(); i++) {
			List<ItemEntity> group = groups.get(i);

			// 只有一堆时没有合并的必要。
			if (group.size() <= 1) {
				continue;
			}

			int total = 0;

			for (ItemEntity entity : group) {
				total += entity.getItem().getCount();
				entity.discard();
			}

			ItemStack prototype = prototypes.get(i);
			int maxStackSize = Math.max(1, prototype.getMaxStackSize());

			// 总数超过一组上限时拆成多组，避免生成非法堆叠。
			while (total > 0) {
				int count = Math.min(total, maxStackSize);
				ItemStack merged = prototype.copy();
				merged.setCount(count);
				spawnMergedItem(level, origin, merged);
				total -= count;
			}
		}
	}

	/** 在起始方块中心生成一个带默认拾取延迟的掉落物。 */
	private static void spawnMergedItem(ServerLevel level, BlockPos origin, ItemStack stack) {
		ItemEntity entity = new ItemEntity(level,
				origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5, stack);
		entity.setDefaultPickUpDelay();
		level.addFreshEntity(entity);
	}

	/** 把所有经验球合并成一颗，并统一生成在起始方块处。 */
	private static void mergeExperience(ServerLevel level, BlockPos origin, List<ExperienceOrb> orbs) {
		if (orbs.size() <= 1) {
			return;
		}

		int total = 0;

		for (ExperienceOrb orb : orbs) {
			total += orb.getValue();
			orb.discard();
		}

		if (total > 0) {
			level.addFreshEntity(new ExperienceOrb(level,
					origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5, total));
		}
	}

	/** 根据挖掘模式收集需要额外连锁挖掉的方块。 */
	private static List<BlockPos> collectVein(ServerLevel level, BlockPos origin, Block targetBlock,
			VeinMineMode mode, Direction face) {
		return switch (mode) {
			case DEFAULT -> collectConnected(level, origin, targetBlock);
			case AREA -> collectArea(level, origin, face);
			case TUNNEL -> collectTunnel(level, origin, face);
		};
	}

	/**
	 * 区域模式：挖掉与准星所指的面平行的一层 N×N 方块。
	 *
	 * <p>N 在配置界面中选择（3、5、9）。例如准星对准方块顶面时，
	 * 平面是水平的（XZ 方向）；对准侧面时，平面是竖直的。
	 * 范围内的所有方块（不论种类）都会被挖掉；起始方块已由玩家
	 * 手动挖掉，所以这里跳过它，其余方块以起始方块为中心对称展开。</p>
	 */
	private static List<BlockPos> collectArea(ServerLevel level, BlockPos origin, Direction face) {
		// 额外连锁的上限 = 全局配置值 - 手动挖掉的 1 个。
		int maxChainBlocks = Math.max(0, VeinMinerConfig.getMaxBlocks() - 1);
		int size = VeinMinerConfig.getAreaSize();
		int start = -(size / 2);
		int end = start + size - 1;
		List<BlockPos> result = new ArrayList<>(Math.min(size * size, maxChainBlocks));

		if (maxChainBlocks <= 0) {
			return result;
		}

		// 面法线的轴决定平面：另外两条轴构成 N×N 平面。
		Direction.Axis axis = face.getAxis();

		for (int a = start; a <= end; a++) {
			for (int b = start; b <= end; b++) {
				BlockPos pos = switch (axis) {
					case X -> origin.offset(0, a, b);
					case Y -> origin.offset(a, 0, b);
					case Z -> origin.offset(a, b, 0);
				};

				// 起始方块现在是空气，会被下面的检查自动跳过。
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

				if (result.size() >= maxChainBlocks) {
					return result;
				}
			}
		}

		return result;
	}

	/**
	 * 直线模式（1xN）：从准星所指的面沿法线向内挖一条直线。
	 *
	 * <p>挖掘方向是“准星所指的面”的反方向：例如对准方块顶面时向下方挖。
	 * 直线长度包含手动挖掉的起始方块，因此最多额外挖
	 * {@code 最多连锁方块数量 - 1} 个位置。直线范围内的所有方块
	 * （不论种类）都会被挖掉；空气、液体和不可破坏的方块直接跳过
	 * 并继续向内。</p>
	 */
	private static List<BlockPos> collectTunnel(ServerLevel level, BlockPos origin, Direction face) {
		// 额外连锁的上限 = 全局配置值 - 手动挖掉的 1 个。
		int maxChainBlocks = Math.max(0, VeinMinerConfig.getMaxBlocks() - 1);
		List<BlockPos> result = new ArrayList<>(maxChainBlocks);

		Direction direction = face.getOpposite();
		BlockPos pos = origin;

		for (int i = 0; i < maxChainBlocks; i++) {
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

	/**
	 * 在没有收到客户端同步的准星面时，用玩家眼睛与方块中心的相对位置
	 * 估算“朝向玩家的那一面”。
	 */
	private static Direction faceTowardPlayer(ServerPlayer player, BlockPos origin) {
		Vec3 delta = player.getEyePosition().subtract(Vec3.atCenterOf(origin));
		double ax = Math.abs(delta.x);
		double ay = Math.abs(delta.y);
		double az = Math.abs(delta.z);

		if (ax >= ay && ax >= az) {
			return delta.x >= 0.0 ? Direction.EAST : Direction.WEST;
		}

		if (ay >= az) {
			return delta.y >= 0.0 ? Direction.UP : Direction.DOWN;
		}

		return delta.z >= 0.0 ? Direction.SOUTH : Direction.NORTH;
	}

	/**
	 * 默认模式：收集与 {@code origin} 相连的同种方块（26 邻域连通）。
	 * 其中草和花被视为同一个分组，可以互相连锁。
	 *
	 * <p>数量上限为配置中的 {@link VeinMinerConfig#getMaxBlocks()} 减 1：
	 * 玩家手动挖掉的第一个方块已经占用了 1 个名额。</p>
	 *
	 * <p>搜索使用优先队列，按到起始方块的曼哈顿距离（|dx|+|dy|+|dz|）
	 * 由近及远处理方块，因此挖出来的空间会呈菱形（八面体）向外扩展，
	 * 而不是 BFS 按切比雪夫距离扩展出的立方体。</p>
	 *
	 * <p>起始方块本身已经是空气，所以搜索时以它周围的方块作为起点，
	 * 而不是起始方块本身。</p>
	 */
	private static List<BlockPos> collectConnected(ServerLevel level, BlockPos origin, Block targetBlock) {
		// 额外连锁的上限 = 全局配置值 - 手动挖掉的 1 个。
		int maxChainBlocks = Math.max(0, VeinMinerConfig.getMaxBlocks() - 1);

		List<BlockPos> vein = new ArrayList<>();
		Set<BlockPos> seen = new HashSet<>();

		// 距离相同时按坐标排序，保证每次结果稳定。
		Comparator<BlockPos> nearestFirst = Comparator
				.comparingInt((BlockPos pos) -> manhattanDistance(origin, pos))
				.thenComparingInt(BlockPos::getY)
				.thenComparingInt(BlockPos::getZ)
				.thenComparingInt(BlockPos::getX);
		PriorityQueue<BlockPos> queue = new PriorityQueue<>(nearestFirst);

		// 以起始方块周围的整个 3x3x3 区域作为搜索起点
		// （起始方块是空气，轮询到时会自动跳过）。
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

		while (!queue.isEmpty() && vein.size() < maxChainBlocks) {
			BlockPos pos = queue.poll();

			// 不要强制加载区块；未加载的方块不可能属于这条矿脉。
			if (!level.isLoaded(pos)) {
				continue;
			}

			BlockState state = level.getBlockState(pos);

			if (state.isAir() || !VeinBlockGroups.isSameGroup(targetBlock, state.getBlock())) {
				continue;
			}

			// 找到同种（或同分组）方块：记录下来，并以它为中心继续向外搜索。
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

	/** 两个方块位置之间的曼哈顿距离（|dx| + |dy| + |dz|）。 */
	private static int manhattanDistance(BlockPos from, BlockPos to) {
		return Math.abs(to.getX() - from.getX())
				+ Math.abs(to.getY() - from.getY())
				+ Math.abs(to.getZ() - from.getZ());
	}
}
