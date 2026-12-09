package zy.sv;

/**
 * 连锁采集的挖掘模式。
 *
 * <p>按住连锁采集键时滚动鼠标滚轮即可在这几种模式之间循环切换。
 * 模式只决定“额外挖哪些方块”，准星所指的那个方块仍然由玩家手动挖掉。</p>
 */
public enum VeinMineMode {
	/** 默认：向四周扩散，挖掉与起始方块相连的同种方块（菱形扩展）。 */
	DEFAULT(0),
	/** 区域：以准星所指的面为基准，挖掉与该面平行的一层 N×N 方块（N 可在配置界面选择 3/6/9）。 */
	AREA(1),
	/** 1xN：从准星所指的面沿法线向内挖一条直线，N 随“最多连锁方块数量”变化。 */
	TUNNEL(2);

	/** 所有模式，用于循环切换。 */
	private static final VeinMineMode[] VALUES = values();

	/** 网络传输使用的稳定编号（不要随意修改）。 */
	private final int id;

	VeinMineMode(int id) {
		this.id = id;
	}

	public int getId() {
		return id;
	}

	/** 切换到下一个模式（滚轮向上）。 */
	public VeinMineMode next() {
		return VALUES[(ordinal() + 1) % VALUES.length];
	}

	/** 切换到上一个模式（滚轮向下）。 */
	public VeinMineMode previous() {
		return VALUES[(ordinal() + VALUES.length - 1) % VALUES.length];
	}

	/** 根据网络编号恢复模式；非法编号回退到默认模式。 */
	public static VeinMineMode byId(int id) {
		for (VeinMineMode mode : VALUES) {
			if (mode.id == id) {
				return mode;
			}
		}

		return DEFAULT;
	}
}
