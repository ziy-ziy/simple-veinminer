package zy.sv.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import zy.sv.SimpleVeinminer;

/**
 * 同步全局配置的数据包。
 *
 * <p>方向：</p>
 * <ul>
 *     <li>客户端 -&gt; 服务端：玩家在配置界面点击保存时发送新配置；</li>
 *     <li>服务端 -&gt; 客户端：玩家加入时、或配置被修改后广播，
 *         客户端据此更新本地设置（描边开关、预览上限和区域大小等）。</li>
 * </ul>
 */
public record VeinMineConfigPayload(int maxBlocks, boolean mergeDrops, boolean outline, int areaSize,
		boolean fastLeafDecay, boolean axeStrip) implements CustomPacketPayload {
	// 唯一的通道 id：simple-veinminer:veinmine_config
	public static final CustomPacketPayload.Type<VeinMineConfigPayload> TYPE =
			new CustomPacketPayload.Type<>(SimpleVeinminer.id("veinmine_config"));

	// 线上依次传输：最多方块数（varint）、是否合并掉落（boolean）、
	// 是否显示描边（boolean）、区域模式的边长（varint）、
	// 是否开启树叶快速腐烂（boolean）、是否开启斧头连锁去皮（boolean）。
	public static final StreamCodec<FriendlyByteBuf, VeinMineConfigPayload> CODEC =
			CustomPacketPayload.codec(VeinMineConfigPayload::write, VeinMineConfigPayload::read);

	private static void write(VeinMineConfigPayload payload, FriendlyByteBuf buf) {
		buf.writeVarInt(payload.maxBlocks());
		buf.writeBoolean(payload.mergeDrops());
		buf.writeBoolean(payload.outline());
		buf.writeVarInt(payload.areaSize());
		buf.writeBoolean(payload.fastLeafDecay());
		buf.writeBoolean(payload.axeStrip());
	}

	private static VeinMineConfigPayload read(FriendlyByteBuf buf) {
		return new VeinMineConfigPayload(buf.readVarInt(), buf.readBoolean(),
				buf.readBoolean(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
	}

	@Override
	public CustomPacketPayload.Type<VeinMineConfigPayload> type() {
		return TYPE;
	}
}
