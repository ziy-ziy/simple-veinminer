package zy.sv;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/**
 * 模组的全局配置。
 *
 * <p>配置保存在 {@code config/simple-veinminer.json} 中，对服务端上所有玩家、
 * 所有存档统一生效。服务端是权威方：客户端在配置界面修改后会把新值发送给
 * 服务端，由服务端保存并广播给所有在线玩家，客户端预览也据此使用同样的设置。</p>
 */
public final class VeinMinerConfig {
	/** 配置文件名（位于游戏目录下的 config 文件夹中）。 */
	public static final String FILE_NAME = "simple-veinminer.json";

	/** 默认的最多连锁方块数（含玩家手动挖掉的 1 个）。 */
	public static final int DEFAULT_MAX_BLOCKS = 64;
	/** 允许设置的最小值。 */
	public static final int MIN_MAX_BLOCKS = 1;
	/** 允许设置的最大值，避免一次操作挖掉过多方块。 */
	public static final int MAX_MAX_BLOCKS = 1024;

	/** 区域模式可选的大小（N×N 中的 N）。 */
	public static final int[] AREA_SIZES = {3, 5, 9};
	/** 默认的区域边长。 */
	public static final int DEFAULT_AREA_SIZE = 3;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** 当前生效的最多连锁方块数。 */
	private static int maxBlocks = DEFAULT_MAX_BLOCKS;
	/** 是否把方块掉落物和经验合并。 */
	private static boolean mergeDrops = false;
	/** 按住连锁采集键瞄准方块时，是否给可连锁的方块绘制描边。 */
	private static boolean outline = true;
	/** 区域模式（3x3 / 5x5 / 9x9）的边长。 */
	private static int areaSize = DEFAULT_AREA_SIZE;
	/** 破坏原木后是否让失去支撑的树叶快速腐烂。 */
	private static boolean fastLeafDecay = false;
	/** 按住连锁采集键用斧头右击原木时，是否连锁去除相连方块的外皮。 */
	private static boolean axeStrip = false;

	private VeinMinerConfig() {
	}

	/** 配置文件路径：config/simple-veinminer.json。 */
	private static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/**
	 * 从配置文件加载配置；如果文件不存在或内容无效，则自动生成一份默认配置。
	 */
	public static synchronized void load() {
		Path path = configPath();

		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				ConfigData data = GSON.fromJson(reader, ConfigData.class);

				if (data != null) {
					maxBlocks = clamp(data.maxBlocks);
					mergeDrops = data.mergeDrops;
					outline = data.outline;
					areaSize = sanitizeAreaSize(data.areaSize);
					fastLeafDecay = data.fastLeafDecay;
					axeStrip = data.axeStrip;
				}
			} catch (Exception e) {
				SimpleVeinminer.LOGGER.warn("读取配置文件 {} 失败，将使用默认值", path, e);
			}
		}

		// 文件不存在或内容被修正过时，重新写出一份规范配置。
		save();
	}

	/** 把当前配置写入配置文件。 */
	public static synchronized void save() {
		Path path = configPath();

		try {
			Files.createDirectories(path.getParent());

			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(new ConfigData(maxBlocks, mergeDrops, outline, areaSize,
						fastLeafDecay, axeStrip), writer);
			}
		} catch (Exception e) {
			SimpleVeinminer.LOGGER.error("保存配置文件 {} 失败", path, e);
		}
	}

	/** @return 当前生效的最多连锁方块数（含手动挖掉的那 1 个） */
	public static synchronized int getMaxBlocks() {
		return maxBlocks;
	}

	/** @return 是否开启了方块与经验掉落合并 */
	public static synchronized boolean isMergeDrops() {
		return mergeDrops;
	}

	/** @return 按住连锁采集键瞄准方块时，是否绘制方块描边 */
	public static synchronized boolean isOutlineEnabled() {
		return outline;
	}

	/** @return 区域模式的边长（3、5 或 9） */
	public static synchronized int getAreaSize() {
		return areaSize;
	}

	/** @return 破坏原木后是否让失去支撑的树叶快速腐烂 */
	public static synchronized boolean isFastLeafDecayEnabled() {
		return fastLeafDecay;
	}

	/** @return 是否开启了斧头连锁去皮 */
	public static synchronized boolean isAxeStripEnabled() {
		return axeStrip;
	}

	/** @return 给定的边长是否是允许的取值（3、5 或 9） */
	private static boolean isValidAreaSize(int value) {
		for (int size : AREA_SIZES) {
			if (size == value) {
				return true;
			}
		}

		return false;
	}

	/** 把无效的边长回退为默认值，避免配置文件里出现奇怪的值。 */
	private static int sanitizeAreaSize(int value) {
		// 旧版本提供过 6x6 选项，现在对应 5x5；保留玩家原本的选择。
		if (value == 6) {
			return 5;
		}

		return isValidAreaSize(value) ? value : DEFAULT_AREA_SIZE;
	}

	/**
	 * 修改全部配置并立即保存到文件。
	 *
	 * @return 实际生效的最多连锁方块数（已限制在允许范围内）
	 */
	public static synchronized int setConfig(int newMaxBlocks, boolean newMergeDrops, boolean newOutline,
			int newAreaSize, boolean newFastLeafDecay, boolean newAxeStrip) {
		apply(newMaxBlocks, newMergeDrops, newOutline, newAreaSize, newFastLeafDecay, newAxeStrip);
		save();
		return maxBlocks;
	}

	/**
	 * 应用服务端同步过来的配置。
	 *
	 * <p>只修改内存中的值，不写入客户端本地文件，避免玩家进入不同服务器时
	 * 把别的服务器的设置留在自己电脑上。</p>
	 */
	public static synchronized void applySyncedConfig(int newMaxBlocks, boolean newMergeDrops, boolean newOutline,
			int newAreaSize, boolean newFastLeafDecay, boolean newAxeStrip) {
		apply(newMaxBlocks, newMergeDrops, newOutline, newAreaSize, newFastLeafDecay, newAxeStrip);
	}

	/** 把一组新值写入内存中的配置（调用者负责持久化与同步）。 */
	private static void apply(int newMaxBlocks, boolean newMergeDrops, boolean newOutline,
			int newAreaSize, boolean newFastLeafDecay, boolean newAxeStrip) {
		maxBlocks = clamp(newMaxBlocks);
		mergeDrops = newMergeDrops;
		outline = newOutline;
		areaSize = sanitizeAreaSize(newAreaSize);
		fastLeafDecay = newFastLeafDecay;
		axeStrip = newAxeStrip;
	}

	/** 把数值限制在 {@link #MIN_MAX_BLOCKS} ~ {@link #MAX_MAX_BLOCKS} 之间。 */
	public static int clamp(int value) {
		return Math.max(MIN_MAX_BLOCKS, Math.min(MAX_MAX_BLOCKS, value));
	}

	/** 配置文件对应的 JSON 结构。 */
	private static final class ConfigData {
		/** 一次连锁采集最多挖掉的方块总数（含手动挖掉的 1 个）。 */
		int maxBlocks = DEFAULT_MAX_BLOCKS;
		/** 是否合并方块掉落与经验。 */
		boolean mergeDrops = false;
		/** 瞄准方块时是否绘制描边；旧版本文件没有该字段时默认为 true。 */
		boolean outline = true;
		/** 区域模式的边长；旧版本文件没有该字段时默认为 3x3。 */
		int areaSize = DEFAULT_AREA_SIZE;
		/** 破坏原木后是否让树叶快速腐烂；旧版本文件没有该字段时默认关闭。 */
		boolean fastLeafDecay = false;
		/** 是否开启斧头连锁去皮；旧版本文件没有该字段时默认关闭。 */
		boolean axeStrip = false;

		ConfigData() {
		}

		ConfigData(int maxBlocks, boolean mergeDrops, boolean outline, int areaSize,
				boolean fastLeafDecay, boolean axeStrip) {
			this.maxBlocks = maxBlocks;
			this.mergeDrops = mergeDrops;
			this.outline = outline;
			this.areaSize = areaSize;
			this.fastLeafDecay = fastLeafDecay;
			this.axeStrip = axeStrip;
		}
	}
}
