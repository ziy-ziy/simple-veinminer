package zy.sv;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 斧头连锁去皮。
 *
 * <p>按住连锁采集键并用斧头右击一个可去皮的方块（如原木）时，
 * 除了起始方块之外，与它相连的所有同种方块也会一起被去除外皮。</p>
 *
 * <p>每个方块都直接调用原版斧头的 {@code useOn} 流程，因此掉落、声音、
 * 耐久消耗和方块属性（例如原木的方向）都与手动去皮完全一致。</p>
 *
 * <p>该功能默认关闭，可在配置界面开启。</p>
 */
public final class VeinStripLogic {
	private VeinStripLogic() {
	}

	/**
	 * 尝试接管一次方块交互。
	 *
	 * @return {@link InteractionResult#SUCCESS} 表示已经处理；
	 *         {@link InteractionResult#PASS} 表示交还给原版
	 */
	public static InteractionResult tryStrip(ServerPlayer player, ServerLevel level,
			InteractionHand hand, BlockHitResult hit) {
		// 只处理主手，避免与副手物品的交互混淆。
		if (hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.PASS;
		}

		if (!VeinMinerConfig.isAxeStripEnabled()) {
			return InteractionResult.PASS;
		}

		// 与连锁采集一致：只有按住连锁采集键时才会触发。
		if (!VeinMinerState.isEnabled(player)) {
			return InteractionResult.PASS;
		}

		BlockPos origin = hit.getBlockPos();

		if (!level.isLoaded(origin)) {
			return InteractionResult.PASS;
		}

		ItemStack tool = player.getItemInHand(hand);

		if (!(tool.getItem() instanceof AxeItem)) {
			return InteractionResult.PASS;
		}

		if (player.isSpectator() || player.getCooldowns().isOnCooldown(tool)) {
			return InteractionResult.PASS;
		}

		BlockState originState = level.getBlockState(origin);
		Block targetBlock = originState.getBlock();

		// 只处理真正可以用斧头去皮的方块；
		// 铜块刮锈、去蜡等其它斧头用途不在本功能范围内。
		if (!AxeItem.STRIPPABLES.containsKey(targetBlock)) {
			return InteractionResult.PASS;
		}

		// 起始方块所在位置必须允许交互；不允许时交还原版（通常会被拒绝）。
		if (!level.mayInteract(player, origin)) {
			return InteractionResult.PASS;
		}

		// 总数包含起始方块，与“最多连锁方块数量”的含义一致。
		List<BlockPos> positions = collectConnected(level, origin, targetBlock,
				VeinMinerConfig.getMaxBlocks());

		for (BlockPos pos : positions) {
			// 工具在连锁过程中损坏时停止。
			if (tool.isEmpty()) {
				break;
			}

			if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) {
				continue;
			}

			BlockState state = level.getBlockState(pos);

			if (!AxeItem.STRIPPABLES.containsKey(state.getBlock())) {
				continue;
			}

			// 调用原版斧头逻辑：替换方块、播放声音、消耗耐久等。
			BlockHitResult blockHit = new BlockHitResult(Vec3.atCenterOf(pos),
					hit.getDirection(), pos, false);
			tool.useOn(new UseOnContext(player, hand, blockHit));
		}

		// 起始方块已被去皮才算处理成功；否则把交互交还给原版。
		boolean changed = level.getBlockState(origin).getBlock() != targetBlock;
		return changed ? InteractionResult.SUCCESS : InteractionResult.PASS;
	}

	/**
	 * 收集与起始方块相连（26 邻域）的所有同种方块，按广度优先顺序排列。
	 *
	 * @param maxBlocks 包含起始方块在内的最大数量
	 */
	private static List<BlockPos> collectConnected(ServerLevel level, BlockPos origin,
			Block targetBlock, int maxBlocks) {
		List<BlockPos> result = new ArrayList<>();
		Set<BlockPos> seen = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();

		result.add(origin);
		seen.add(origin);
		queue.add(origin);

		while (!queue.isEmpty() && result.size() < maxBlocks) {
			BlockPos pos = queue.poll();

			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dz = -1; dz <= 1; dz++) {
						if (dx == 0 && dy == 0 && dz == 0) {
							continue;
						}

						BlockPos neighbor = pos.offset(dx, dy, dz);

						if (!seen.add(neighbor) || !level.isLoaded(neighbor)) {
							continue;
						}

						if (level.getBlockState(neighbor).getBlock() != targetBlock) {
							continue;
						}

						result.add(neighbor);
						queue.add(neighbor);

						if (result.size() >= maxBlocks) {
							return result;
						}
					}
				}
			}
		}

		return result;
	}
}
