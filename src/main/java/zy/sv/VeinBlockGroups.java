package zy.sv;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 方块分组：默认连锁模式下，某些方块会被视为同一种，从而一起连锁。
 *
 * <p>目前只有“草与花”归为一组：破坏短草、蕨、高草、大型蕨、枯萎的灌木、
 * 灌木、萤火虫灌木、干草丛或任意一种花时，相连的其他草/花也会被一起
 * 连锁挖掉，而不是只能连锁完全相同的方块。</p>
 */
public final class VeinBlockGroups {
	private VeinBlockGroups() {
	}

	/** @return 两个方块是否属于同一个连锁分组 */
	public static boolean isSameGroup(Block origin, Block candidate) {
		if (origin == candidate) {
			return true;
		}

		return isGrassOrFlower(origin) && isGrassOrFlower(candidate);
	}

	/** @return 是否是草或花（含高草、大型蕨、枯萎的灌木等矮植物） */
	public static boolean isGrassOrFlower(Block block) {
		if (block == Blocks.SHORT_GRASS || block == Blocks.FERN
				|| block == Blocks.TALL_GRASS || block == Blocks.LARGE_FERN
				|| block == Blocks.DEAD_BUSH || block == Blocks.BUSH
				|| block == Blocks.FIREFLY_BUSH
				|| block == Blocks.SHORT_DRY_GRASS || block == Blocks.TALL_DRY_GRASS) {
			return true;
		}

		// 所有小型花和大型花都在 #minecraft:flowers 标签中。
		return block.defaultBlockState().is(BlockTags.FLOWERS);
	}
}
