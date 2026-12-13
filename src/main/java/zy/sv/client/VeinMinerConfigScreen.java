package zy.sv.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import zy.sv.VeinMinerConfig;
import zy.sv.network.VeinMineConfigPayload;

/**
 * 连锁采集配置界面。
 *
 * <p>可以修改：</p>
 * <ul>
 *     <li>最多连锁方块数量；</li>
 *     <li>是否合并方块掉落与经验；</li>
 *     <li>是否绘制方块描边；</li>
 *     <li>破坏原木后是否让树叶快速腐烂；</li>
 *     <li>是否开启斧头连锁去皮；</li>
 *     <li>区域模式的大小（3x3、5x5、9x9）。</li>
 * </ul>
 *
 * <p>点击保存后：单机、局域网主机或服务端未安装本模组时，写入本地配置文件；
 * 连接的是装有本模组的多人服务器时，只把新配置发送给服务端，由服务端保存并
 * 广播给所有玩家（全局生效），不修改客户端本地文件。</p>
 */
public class VeinMinerConfigScreen extends Screen {
	private static final int WIDGET_HEIGHT = 20;
	private static final int MAX_CONTENT_WIDTH = 300;

	private static final int TITLE_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFFE0E0E0;
	private static final int ERROR_COLOR = 0xFFFF5555;

	/** 输入最多连锁方块数量的文本框。 */
	private EditBox maxBlocksBox;
	/** 合并掉落开关按钮。 */
	private Button mergeDropsButton;
	/** 方块描边开关按钮。 */
	private Button outlineButton;
	/** 区域大小（3x3 / 5x5 / 9x9）循环切换按钮。 */
	private Button areaSizeButton;
	/** 树叶快速腐烂开关按钮。 */
	private Button leafDecayButton;
	/** 斧头连锁去皮开关按钮。 */
	private Button axeStripButton;

	/** 界面上临时保存的合并掉落开关状态，点击保存后才真正应用。 */
	private boolean mergeDropsValue;
	/** 界面上临时保存的描边开关状态，点击保存后才真正应用。 */
	private boolean outlineValue;
	/** 界面上临时保存的树叶快速腐烂开关状态，点击保存后才真正应用。 */
	private boolean leafDecayValue;
	/** 界面上临时保存的斧头连锁去皮开关状态，点击保存后才真正应用。 */
	private boolean axeStripValue;
	/** 界面上临时保存的区域边长，点击保存后才真正应用。 */
	private int areaSizeValue;

	/** 输入无效时显示的错误提示；为 null 表示没有错误。 */
	private Component errorMessage;

	/** 关闭界面后返回的父界面；为 null 时直接回到游戏。 */
	private final Screen parent;

	public VeinMinerConfigScreen() {
		this(null);
	}

	/**
	 * @param parent 关闭后返回的父界面，例如 Mod Menu 的模组列表；
	 *               为 {@code null} 时直接回到游戏
	 */
	public VeinMinerConfigScreen(Screen parent) {
		super(Component.translatable("screen.simple-veinminer.config.title"));
		this.parent = parent;
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	/** 内容区域的起始 y 坐标；窗口更大时整体下移，保持大致居中。 */
	private int contentTop() {
		return Math.max(8, this.height / 2 - 116);
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int contentWidth = Math.min(MAX_CONTENT_WIDTH, this.width - 40);
		int contentTop = this.contentTop();
		int left = centerX - contentWidth / 2;

		this.mergeDropsValue = VeinMinerConfig.isMergeDrops();
		this.outlineValue = VeinMinerConfig.isOutlineEnabled();
		this.leafDecayValue = VeinMinerConfig.isFastLeafDecayEnabled();
		this.axeStripValue = VeinMinerConfig.isAxeStripEnabled();
		this.areaSizeValue = VeinMinerConfig.getAreaSize();

		// 最多连锁方块数量输入框，与其他控件同宽。
		this.maxBlocksBox = new EditBox(this.font, left, contentTop + 30,
				contentWidth, WIDGET_HEIGHT,
				this.maxBlocksLabel());
		this.maxBlocksBox.setMaxLength(4);
		this.maxBlocksBox.setValue(Integer.toString(VeinMinerConfig.getMaxBlocks()));
		this.addRenderableWidget(this.maxBlocksBox);

		// 合并掉落开关；按钮文字会随开/关状态变化。
		this.mergeDropsButton = Button.builder(this.mergeDropsLabel(),
						button -> {
							this.mergeDropsValue = !this.mergeDropsValue;
							button.setMessage(this.mergeDropsLabel());
						})
				.bounds(left, contentTop + 54, contentWidth, WIDGET_HEIGHT)
				.build();
		this.addRenderableWidget(this.mergeDropsButton);

		// 描边开关；按钮文字会随开/关状态变化。
		this.outlineButton = Button.builder(this.outlineLabel(),
						button -> {
							this.outlineValue = !this.outlineValue;
							button.setMessage(this.outlineLabel());
						})
				.bounds(left, contentTop + 78, contentWidth, WIDGET_HEIGHT)
				.build();
		this.addRenderableWidget(this.outlineButton);

		// 区域大小按钮：每点一次在 3x3 → 5x5 → 9x9 之间循环。
		this.areaSizeButton = Button.builder(this.areaSizeLabel(),
						button -> {
							this.areaSizeValue = this.nextAreaSize(this.areaSizeValue);
							button.setMessage(this.areaSizeLabel());
						})
				.bounds(left, contentTop + 102, contentWidth, WIDGET_HEIGHT)
				.build();
		this.addRenderableWidget(this.areaSizeButton);

		// 树叶快速腐烂开关；按钮文字会随开/关状态变化。
		this.leafDecayButton = Button.builder(this.leafDecayLabel(),
						button -> {
							this.leafDecayValue = !this.leafDecayValue;
							button.setMessage(this.leafDecayLabel());
						})
				.bounds(left, contentTop + 126, contentWidth, WIDGET_HEIGHT)
				.build();
		this.addRenderableWidget(this.leafDecayButton);

		// 斧头连锁去皮开关；按钮文字会随开/关状态变化。
		this.axeStripButton = Button.builder(this.axeStripLabel(),
						button -> {
							this.axeStripValue = !this.axeStripValue;
							button.setMessage(this.axeStripLabel());
						})
				.bounds(left, contentTop + 150, contentWidth, WIDGET_HEIGHT)
				.build();
		this.addRenderableWidget(this.axeStripButton);

		// 连锁成熟农作物并种植：功能尚在开发中，按钮置灰不可点击。
		Button cropCycleButton = Button.builder(
						Component.translatable("screen.simple-veinminer.config.crop_cycle"),
						button -> {
						})
				.bounds(left, contentTop + 174, contentWidth, WIDGET_HEIGHT)
				.build();
		cropCycleButton.active = false;
		this.addRenderableWidget(cropCycleButton);

		this.setInitialFocus(this.maxBlocksBox);

		// 保存 / 取消按钮。
		int buttonY = contentTop + 212;
		int buttonWidth = (contentWidth - 8) / 2;

		this.addRenderableWidget(Button.builder(
						Component.translatable("screen.simple-veinminer.config.save"),
						button -> this.save())
				.bounds(left, buttonY, buttonWidth, WIDGET_HEIGHT)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.translatable("screen.simple-veinminer.config.cancel"),
						button -> this.onClose())
				.bounds(left + buttonWidth + 8, buttonY,
						buttonWidth, WIDGET_HEIGHT)
				.build());
	}

	private Component maxBlocksLabel() {
		return Component.translatable("screen.simple-veinminer.config.max_blocks",
				VeinMinerConfig.MIN_MAX_BLOCKS, VeinMinerConfig.MAX_MAX_BLOCKS);
	}

	private Component mergeDropsLabel() {
		return Component.translatable(this.mergeDropsValue
				? "screen.simple-veinminer.config.merge_drops.on"
				: "screen.simple-veinminer.config.merge_drops.off");
	}

	private Component outlineLabel() {
		return Component.translatable(this.outlineValue
				? "screen.simple-veinminer.config.outline.on"
				: "screen.simple-veinminer.config.outline.off");
	}

	private Component leafDecayLabel() {
		return Component.translatable(this.leafDecayValue
				? "screen.simple-veinminer.config.leaf_decay.on"
				: "screen.simple-veinminer.config.leaf_decay.off");
	}

	private Component axeStripLabel() {
		return Component.translatable(this.axeStripValue
				? "screen.simple-veinminer.config.axe_strip.on"
				: "screen.simple-veinminer.config.axe_strip.off");
	}

	private Component areaSizeLabel() {
		return Component.translatable("screen.simple-veinminer.config.area_size",
				this.areaSizeValue, this.areaSizeValue);
	}

	/** 在 3x3 → 5x5 → 9x9 之间循环。 */
	private int nextAreaSize(int current) {
		int[] sizes = VeinMinerConfig.AREA_SIZES;

		for (int i = 0; i < sizes.length; i++) {
			if (sizes[i] == current) {
				return sizes[(i + 1) % sizes.length];
			}
		}

		return VeinMinerConfig.DEFAULT_AREA_SIZE;
	}

	/** 校验输入、保存或发送全部配置。 */
	private void save() {
		String text = this.maxBlocksBox.getValue().trim();
		int value;

		try {
			value = Integer.parseInt(text);
		} catch (NumberFormatException e) {
			this.showInvalidInput();
			return;
		}

		if (value < VeinMinerConfig.MIN_MAX_BLOCKS || value > VeinMinerConfig.MAX_MAX_BLOCKS) {
			this.showInvalidInput();
			return;
		}

		boolean serverHasMod = ClientPlayNetworking.canSend(VeinMineConfigPayload.TYPE);

		// 连接的是装有本模组的多人服务器时，服务端是权威方：只发送意图，
		// 不写本地文件。非服主的修改即使被服务端拒绝，也不会污染本地配置。
		if (serverHasMod && !this.minecraft.hasSingleplayerServer()) {
			ClientPlayNetworking.send(new VeinMineConfigPayload(
					value, this.mergeDropsValue, this.outlineValue, this.areaSizeValue,
					this.leafDecayValue, this.axeStripValue));
			this.onClose();
			return;
		}

		// 单机、局域网主机，或服务端没有安装本模组：本地保存。
		int applied = VeinMinerConfig.setConfig(value, this.mergeDropsValue, this.outlineValue,
				this.areaSizeValue, this.leafDecayValue, this.axeStripValue);

		// 单机/局域网主机同时装有本模组时，再同步给服务端，由它广播给其他玩家。
		if (serverHasMod) {
			ClientPlayNetworking.send(new VeinMineConfigPayload(
					applied, VeinMinerConfig.isMergeDrops(),
					VeinMinerConfig.isOutlineEnabled(), VeinMinerConfig.getAreaSize(),
					VeinMinerConfig.isFastLeafDecayEnabled(),
					VeinMinerConfig.isAxeStripEnabled()));
		}

		this.onClose();
	}

	/** 设置并显示输入错误提示。 */
	private void showInvalidInput() {
		this.errorMessage = Component.translatable("screen.simple-veinminer.config.invalid",
				VeinMinerConfig.MIN_MAX_BLOCKS, VeinMinerConfig.MAX_MAX_BLOCKS);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		int centerX = this.width / 2;
		int contentTop = this.contentTop();

		// 标题与说明文字。背景由 Screen 在调用本方法之前自动绘制。
		extractor.centeredText(this.font, this.title, centerX, contentTop, TITLE_COLOR);
		extractor.centeredText(this.font, this.maxBlocksLabel(), centerX,
				contentTop + 18, LABEL_COLOR);

		if (this.errorMessage != null) {
			extractor.centeredText(this.font, this.errorMessage, centerX,
					contentTop + 198, ERROR_COLOR);
		}

		// 让 Screen 绘制所有子控件（输入框、按钮）。
		super.extractRenderState(extractor, mouseX, mouseY, partialTick);
	}
}
