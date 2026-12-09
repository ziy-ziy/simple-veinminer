package zy.sv.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import zy.sv.SimpleVeinminer;

/**
 * 客户端发送给服务端的连锁采集状态。
 *
 * <p>包含三项信息：</p>
 * <ul>
 *     <li>是否按住连锁采集键；</li>
 *     <li>当前挖掘模式（默认 / 3x3 / 1xN）；</li>
 *     <li>准星所指方块的面（用于决定挖掘方向），没有瞄准方块时为 -1。</li>
 * </ul>
 *
 * <p>服务端按玩家保存这些状态，用来判断手动破坏方块时是否触发连锁，
 * 以及应该按什么形状连锁、朝哪个方向连锁。</p>
 */
public record VeinMineModePayload(boolean enabled, int mode, int face) implements CustomPacketPayload {
	/** 没有瞄准方块时使用的面编号。 */
	public static final int NO_FACE = -1;

	// 唯一的通道 id：simple-veinminer:veinmine_mode
	public static final CustomPacketPayload.Type<VeinMineModePayload> TYPE =
			new CustomPacketPayload.Type<>(SimpleVeinminer.id("veinmine_mode"));

	// 线上依次传输：是否开启（boolean）、模式编号（varint）、面编号（byte）。
	public static final StreamCodec<FriendlyByteBuf, VeinMineModePayload> CODEC =
			CustomPacketPayload.codec(VeinMineModePayload::write, VeinMineModePayload::read);

	private static void write(VeinMineModePayload payload, FriendlyByteBuf buf) {
		buf.writeBoolean(payload.enabled());
		buf.writeVarInt(payload.mode());
		// 面编号范围是 -1 ~ 5，一个 byte 足够。
		buf.writeByte(payload.face());
	}

	private static VeinMineModePayload read(FriendlyByteBuf buf) {
		boolean enabled = buf.readBoolean();
		int mode = buf.readVarInt();
		int face = buf.readByte();
		return new VeinMineModePayload(enabled, mode, face);
	}

	@Override
	public CustomPacketPayload.Type<VeinMineModePayload> type() {
		return TYPE;
	}
}
