package zy.sv.client;

import java.util.List;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import zy.sv.VeinCollector;
import zy.sv.VeinMineMode;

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
	 *         如果 {@code origin} 是空气或不可破坏的方块，则返回空列表
	 */
	public static List<BlockPos> collect(ClientLevel level, BlockPos origin, VeinMineMode mode, Direction face) {
		BlockState originState = level.getBlockState(origin);

		// 空气和不可破坏的方块不参与连锁。
		// 这里特意不检查手持工具：服务端连锁也不要求工具，预览需要与之一致。
		if (originState.isAir() || originState.getDestroySpeed(level, origin) < 0.0F) {
			return List.of();
		}

		// 客户端上起始方块还在，会计入预览；统计逻辑与服务端共用。
		return VeinCollector.collect(level, origin, originState.getBlock(), face, mode, true);
	}
}
