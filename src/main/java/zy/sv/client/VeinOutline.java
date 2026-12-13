package zy.sv.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import zy.sv.VeinMinerConfig;

/**
 * 按住连锁采集键时，为即将被连锁挖掉的方块绘制描边。
 *
 * <p>描边只保留整条矿脉的外轮廓：相邻方块之间共享的棱会被去掉，
 * 不会出现一格一格的网格线。描边使用关闭深度测试的线条渲染类型，
 * 因此被其他方块挡住的部分也能看见。</p>
 *
 * <p>预览位置由 {@link VeinPreview} 每个客户端 tick 计算一次，
 * 这里只负责把它们转换成外轮廓线段并在世界渲染阶段画出来。
 * 是否显示描边由配置文件中的 {@code outline} 选项控制，可以在配置界面里修改。</p>
 */
public final class VeinOutline {
	/** 描边颜色：青色。 */
	private static final int OUTLINE_COLOR = 0xFF00E5FF;

	/**
	 * 关闭深度测试的线条渲染类型。
	 *
	 * <p>深度比较始终通过且不写入深度，所以描边可以透过方块显示；
	 * 着色器与顶点格式沿用原版 {@code RenderTypes.lines()}。</p>
	 */
	private static final RenderType SEE_THROUGH_LINES = createSeeThroughLines();

	/** 当前需要描边的外轮廓线段。 */
	private static List<Segment> segments = List.of();
	/** 上一次计算描边时的预览位置，用于避免重复计算。 */
	private static List<BlockPos> lastPositions = List.of();

	private VeinOutline() {
	}

	/** 注册世界渲染事件。 */
	public static void register() {
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outlineState) -> {
			// 描边功能被关闭，或当前没有预览时，保持原版准星方块的黑色描边。
			if (!VeinMinerConfig.isOutlineEnabled() || segments.isEmpty()) {
				return true;
			}

			Vec3 camera = context.levelState().cameraRenderState.pos;
			VertexConsumer consumer = context.bufferSource().getBuffer(SEE_THROUGH_LINES);
			PoseStack.Pose pose = context.poseStack().last();
			float lineWidth = context.gameRenderer().getGameRenderState().windowRenderState.appropriateLineWidth;

			// 方块坐标要减去摄像机位置，转换成与其余世界几何一致的相对坐标。
			for (Segment segment : segments) {
				addVertex(consumer, pose, camera,
						segment.x1(), segment.y1(), segment.z1(),
						segment.nx(), segment.ny(), segment.nz(), lineWidth);
				addVertex(consumer, pose, camera,
						segment.x2(), segment.y2(), segment.z2(),
						segment.nx(), segment.ny(), segment.nz(), lineWidth);
			}

			// 返回 false：取消原版对准星方块的黑色描边，
			// 避免它和上面绘制的青色描边重叠。
			return false;
		});
	}

	/** 更新预览位置；传入空列表表示清除描边。 */
	public static void setPositions(List<BlockPos> positions) {
		// 位置没有变化（例如按住按键站着不动）时不需要重新计算轮廓。
		if (positions.equals(lastPositions)) {
			return;
		}

		lastPositions = List.copyOf(positions);

		if (positions.isEmpty()) {
			segments = List.of();
			return;
		}

		// 用打包后的 long 保存矿脉位置，避免为相邻方块检查创建大量 BlockPos。
		Set<Long> vein = new HashSet<>(positions.size() * 2);

		for (BlockPos pos : positions) {
			vein.add(pos.asLong());
		}

		List<Segment> result = new ArrayList<>(positions.size() * 3);

		for (BlockPos pos : positions) {
			collectOutlineEdges(pos.getX(), pos.getY(), pos.getZ(), vein, result);
		}

		segments = List.copyOf(result);
	}

	/** 清除描边（例如松开按键或没有瞄准方块时）。 */
	public static void clear() {
		lastPositions = List.of();
		segments = List.of();
	}

	/**
	 * 找出一个方块 12 条棱中属于矿脉外轮廓的那些。
	 *
	 * <p>每条棱周围有 4 个方块。只有当其中恰好 1 个属于矿脉时，
	 * 这条棱才位于矿脉的外表面；如果 2 个及以上属于矿脉，
	 * 说明它是相邻方块之间的内部棱，直接跳过。</p>
	 */
	private static void collectOutlineEdges(int x, int y, int z, Set<Long> vein, List<Segment> out) {
		// 平行于 X 轴的 4 条棱。
		for (int a = 0; a <= 1; a++) {
			for (int b = 0; b <= 1; b++) {
				int fy = y + a;
				int fz = z + b;

				if (countVeinCells(vein,
						BlockPos.asLong(x, fy - 1, fz - 1),
						BlockPos.asLong(x, fy, fz - 1),
						BlockPos.asLong(x, fy - 1, fz),
						BlockPos.asLong(x, fy, fz)) == 1) {
					out.add(new Segment(x, fy, fz, x + 1, fy, fz, 1.0F, 0.0F, 0.0F));
				}
			}
		}

		// 平行于 Y 轴的 4 条棱。
		for (int a = 0; a <= 1; a++) {
			for (int b = 0; b <= 1; b++) {
				int fx = x + a;
				int fz = z + b;

				if (countVeinCells(vein,
						BlockPos.asLong(fx - 1, y, fz - 1),
						BlockPos.asLong(fx, y, fz - 1),
						BlockPos.asLong(fx - 1, y, fz),
						BlockPos.asLong(fx, y, fz)) == 1) {
					out.add(new Segment(fx, y, fz, fx, y + 1, fz, 0.0F, 1.0F, 0.0F));
				}
			}
		}

		// 平行于 Z 轴的 4 条棱。
		for (int a = 0; a <= 1; a++) {
			for (int b = 0; b <= 1; b++) {
				int fx = x + a;
				int fy = y + b;

				if (countVeinCells(vein,
						BlockPos.asLong(fx - 1, fy - 1, z),
						BlockPos.asLong(fx, fy - 1, z),
						BlockPos.asLong(fx - 1, fy, z),
						BlockPos.asLong(fx, fy, z)) == 1) {
					out.add(new Segment(fx, fy, z, fx, fy, z + 1, 0.0F, 0.0F, 1.0F));
				}
			}
		}
	}

	/** 统计一条棱周围 4 个方块中有几个属于矿脉。 */
	private static int countVeinCells(Set<Long> vein, long a, long b, long c, long d) {
		int count = 0;

		if (vein.contains(a)) {
			count++;
		}
		if (vein.contains(b)) {
			count++;
		}
		if (vein.contains(c)) {
			count++;
		}
		if (vein.contains(d)) {
			count++;
		}

		return count;
	}

	/** 往线条缓冲区写入一个顶点。 */
	private static void addVertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 camera,
			double x, double y, double z,
			float nx, float ny, float nz, float lineWidth) {
		consumer.addVertex(pose,
						(float) (x - camera.x),
						(float) (y - camera.y),
						(float) (z - camera.z))
				.setColor(OUTLINE_COLOR)
				.setNormal(pose, nx, ny, nz)
				.setLineWidth(lineWidth);
	}

	/** 创建一条始终通过深度测试、且不写深度的线条渲染类型。 */
	private static RenderType createSeeThroughLines() {
		// 与原版线条着色器所需的矩阵、雾和全局参数保持一致。
		RenderPipeline.Snippet uniforms = RenderPipeline.builder()
				.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
				.withUniform("Projection", UniformType.UNIFORM_BUFFER)
				.withUniform("Fog", UniformType.UNIFORM_BUFFER)
				.withUniform("Globals", UniformType.UNIFORM_BUFFER)
				.buildSnippet();

		RenderPipeline pipeline = RenderPipeline.builder(uniforms)
				.withLocation("pipeline/simple_veinminer_outline")
				.withVertexShader("core/rendertype_lines")
				.withFragmentShader("core/rendertype_lines")
				.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
				.withCull(false)
				.withVertexFormat(DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, VertexFormat.Mode.LINES)
				// ALWAYS_PASS：无论深度缓冲里有什么都绘制，实现“透过方块可见”；
				// writeDepth = false：描边不污染深度缓冲。
				.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
				.build();

		registerIrisPipeline(pipeline);

		return RenderType.create("simple_veinminer:outline",
				RenderSetup.builder(pipeline).createRenderSetup());
	}

	/**
	 * 有 Iris 光影时，把管线登记到它的着色器映射中。
	 *
	 * <p>Iris 只绘制自己认识的管线，未登记的管线在光影下会被直接跳过。
	 * 通过公开 API 把管线对应到 {@code IrisProgram.LINES}；使用反射调用，
	 * 避免把 Iris 变成必需依赖。</p>
	 */
	private static void registerIrisPipeline(RenderPipeline pipeline) {
		if (!FabricLoader.getInstance().isModLoaded("iris")) {
			return;
		}

		try {
			Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Class<?> programClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
			Object api = apiClass.getMethod("getInstance").invoke(null);
			Object lines = programClass.getField("LINES").get(null);
			apiClass.getMethod("assignPipeline", RenderPipeline.class, programClass)
					.invoke(api, pipeline, lines);
		} catch (ReflectiveOperationException | LinkageError ignored) {
			// Iris 版本过旧、没有这个 API 时退回普通渲染（光影下描边可能不显示）。
		}
	}

	/** 一条矿脉外轮廓线段（世界坐标）。 */
	private record Segment(double x1, double y1, double z1,
			double x2, double y2, double z2,
			float nx, float ny, float nz) {
	}
}
