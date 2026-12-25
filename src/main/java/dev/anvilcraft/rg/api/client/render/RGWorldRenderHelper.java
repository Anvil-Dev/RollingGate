package dev.anvilcraft.rg.api.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.anvilcraft.lib.v2.rendering.projection.ProjectionRenderer;
import dev.anvilcraft.lib.v2.util.OutlineUtil;
import dev.anvilcraft.lib.v2.util.ShapeUtil;
import dev.anvilcraft.lib.v2.util.client.Line;
import dev.anvilcraft.rg.RollingGate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Shared 26.4.1 3D world overlay rendering facade wrapping NeoForge's
 * {@link ExtractLevelRenderStateEvent} + {@link SubmitCustomGeometryEvent} pipeline
 * and AnvilLib's {@link OutlineUtil}, {@link ShapeUtil}, and {@link ProjectionRenderer}.
 * <p>
 * Addon mods (WorldOverlays, BuildTweaks, CameraTweaks, LitematicaRG, etc.) can register
 * a {@link WorldOverlayRenderer} without writing any Mixins or boilerplate render state keys.
 */
public final class RGWorldRenderHelper {
    private static final ContextKey<FrameBatch> FRAME_BATCH_KEY = new ContextKey<>(RollingGate.id("world_overlay_batch"));
    private static final Map<Identifier, WorldOverlayRenderer> RENDERERS = new ConcurrentHashMap<>();
    private static boolean initialized = false;

    private RGWorldRenderHelper() {
    }

    /**
     * Hooks into NeoForge's level render state extraction and custom geometry submission events.
     * Called automatically by {@link dev.anvilcraft.rg.client.RollingGateClient}.
     */
    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        NeoForge.EVENT_BUS.addListener(RGWorldRenderHelper::onExtractLevelRenderState);
        NeoForge.EVENT_BUS.addListener(RGWorldRenderHelper::onSubmitCustomGeometry);
    }

    /**
     * Registers a named world overlay renderer callback.
     */
    public static void register(@NotNull Identifier id, @NotNull WorldOverlayRenderer renderer) {
        RENDERERS.put(id, renderer);
    }

    /**
     * Unregisters a previously registered world overlay renderer.
     */
    public static void unregister(@NotNull Identifier id) {
        RENDERERS.remove(id);
    }

    /**
     * Extracts merged outer boundary edges from a list of AABBs using AnvilLib's {@link OutlineUtil}.
     */
    public static @NotNull List<Line> extractMergedOutline(@NotNull List<AABB> boxes) {
        return OutlineUtil.extractOutline(boxes);
    }

    /**
     * Combines multiple {@link VoxelShape}s efficiently using AnvilLib's {@link ShapeUtil}.
     */
    public static @NotNull VoxelShape unionShapes(@NotNull Collection<VoxelShape> shapes) {
        if (shapes.isEmpty()) {
            return Shapes.empty();
        }
        return ShapeUtil.merge(shapes.toArray(VoxelShape[]::new));
    }

    /**
     * Creates a new AnvilLib {@link ProjectionRenderer} for ghost block / schematic projection rendering.
     */
    public static @NotNull ProjectionRenderer createProjectionRenderer() {
        return new ProjectionRenderer();
    }

    private static void onExtractLevelRenderState(@NotNull ExtractLevelRenderStateEvent event) {
        if (RENDERERS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        LevelRenderState state = event.getRenderState();
        Vec3 cameraPos = state.cameraRenderState.pos;
        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float defaultLineWidth = mc.getWindow().getAppropriateLineWidth();

        FrameBatch batch = new FrameBatch();
        RenderContext ctx = new RenderContext(level, cameraPos, partialTick, defaultLineWidth, state, batch);
        for (WorldOverlayRenderer renderer : RENDERERS.values()) {
            try {
                renderer.collect(ctx);
            } catch (Exception e) {
                RollingGate.LOGGER.error("Error in RGWorldRenderHelper renderer", e);
            }
        }
        if (!batch.isEmpty()) {
            state.setRenderData(FRAME_BATCH_KEY, batch);
        }
    }

    private static void onSubmitCustomGeometry(@NotNull SubmitCustomGeometryEvent event) {
        LevelRenderState state = event.getLevelRenderState();
        FrameBatch batch = state.getRenderData(FRAME_BATCH_KEY);
        if (batch == null || batch.isEmpty()) {
            return;
        }
        SubmitNodeCollector collector = event.getSubmitNodeCollector();
        PoseStack poses = event.getPoseStack();
        Vec3 camera = state.cameraRenderState.pos;

        if (!batch.lines.isEmpty()) {
            List<ColoredLine> lines = batch.lines;
            collector.submitCustomGeometry(poses, RenderTypes.lines(), (pose, consumer) -> {
                for (ColoredLine line : lines) {
                    emitLine(pose, consumer, camera, line.start(), line.end(), line.argb(), line.width());
                }
            });
        }

        if (!batch.translucentLines.isEmpty()) {
            List<ColoredLine> lines = batch.translucentLines;
            collector.submitCustomGeometry(poses, RenderTypes.linesTranslucent(), (pose, consumer) -> {
                for (ColoredLine line : lines) {
                    emitLine(pose, consumer, camera, line.start(), line.end(), line.argb(), line.width());
                }
            });
        }

        if (!batch.quads.isEmpty()) {
            List<ColoredQuad> quads = batch.quads;
            collector.submitCustomGeometry(poses, RenderTypes.debugQuads(), (pose, consumer) -> {
                for (ColoredQuad q : quads) {
                    emitQuad(pose, consumer, camera, q.p1(), q.p2(), q.p3(), q.p4(), q.argb());
                }
            });
        }

        for (ShapeOutlineEntry shape : batch.shapes) {
            poses.pushPose();
            try {
                poses.translate(shape.origin().getX() - camera.x, shape.origin().getY() - camera.y, shape.origin().getZ() - camera.z);
                collector.submitShapeOutline(poses, shape.shape(), RenderTypes.lines(), shape.argb(), shape.width(), shape.translucent());
            } finally {
                poses.popPose();
            }
        }

        for (CustomEntry custom : batch.customEntries) {
            collector.submitCustomGeometry(poses, custom.renderType(), (pose, consumer) -> custom.drawer().accept(pose, consumer));
        }
    }

    private static void emitLine(PoseStack.Pose pose, VertexConsumer consumer, Vec3 camera, Vec3 start, Vec3 end, int argb, float width) {
        float dx = (float) (end.x - start.x);
        float dy = (float) (end.y - start.y);
        float dz = (float) (end.z - start.z);
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-6F) {
            return;
        }
        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;
        consumer.addVertex(pose.pose(), (float) (start.x - camera.x), (float) (start.y - camera.y), (float) (start.z - camera.z))
            .setColor(argb)
            .setLineWidth(width)
            .setNormal(pose, nx, ny, nz);
        consumer.addVertex(pose.pose(), (float) (end.x - camera.x), (float) (end.y - camera.y), (float) (end.z - camera.z))
            .setColor(argb)
            .setLineWidth(width)
            .setNormal(pose, nx, ny, nz);
    }

    private static void emitQuad(PoseStack.Pose pose, VertexConsumer consumer, Vec3 camera, Vec3 p1, Vec3 p2, Vec3 p3, Vec3 p4, int argb) {
        consumer.addVertex(pose.pose(), (float) (p1.x - camera.x), (float) (p1.y - camera.y), (float) (p1.z - camera.z))
            .setColor(argb);
        consumer.addVertex(pose.pose(), (float) (p2.x - camera.x), (float) (p2.y - camera.y), (float) (p2.z - camera.z))
            .setColor(argb);
        consumer.addVertex(pose.pose(), (float) (p3.x - camera.x), (float) (p3.y - camera.y), (float) (p3.z - camera.z))
            .setColor(argb);
        consumer.addVertex(pose.pose(), (float) (p4.x - camera.x), (float) (p4.y - camera.y), (float) (p4.z - camera.z))
            .setColor(argb);
    }

    @FunctionalInterface
    public interface WorldOverlayRenderer {
        void collect(@NotNull RenderContext ctx);
    }

    /**
     * Per-frame collection context passed to {@link WorldOverlayRenderer}s during
     * {@link ExtractLevelRenderStateEvent}.
     */
    public static final class RenderContext {
        private final ClientLevel level;
        private final Vec3 cameraPos;
        private final float partialTick;
        private final float defaultLineWidth;
        private final LevelRenderState levelRenderState;
        private final FrameBatch batch;

        private RenderContext(
            ClientLevel level,
            Vec3 cameraPos,
            float partialTick,
            float defaultLineWidth,
            LevelRenderState levelRenderState,
            FrameBatch batch
        ) {
            this.level = level;
            this.cameraPos = cameraPos;
            this.partialTick = partialTick;
            this.defaultLineWidth = defaultLineWidth;
            this.levelRenderState = levelRenderState;
            this.batch = batch;
        }

        public ClientLevel level() {
            return this.level;
        }

        public Vec3 cameraPos() {
            return this.cameraPos;
        }

        public float partialTick() {
            return this.partialTick;
        }

        public float defaultLineWidth() {
            return this.defaultLineWidth;
        }

        public LevelRenderState levelRenderState() {
            return this.levelRenderState;
        }

        public void drawLine(@NotNull Vec3 start, @NotNull Vec3 end, int argb, float lineWidth) {
            if (((argb >>> 24) & 0xFF) < 255) {
                this.batch.translucentLines.add(new ColoredLine(start, end, argb, lineWidth));
            } else {
                this.batch.lines.add(new ColoredLine(start, end, argb, lineWidth));
            }
        }

        public void drawLine(@NotNull Vec3 start, @NotNull Vec3 end, int argb) {
            this.drawLine(start, end, argb, this.defaultLineWidth);
        }

        public void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb, float lineWidth) {
            this.drawLine(new Vec3(x1, y1, z1), new Vec3(x2, y2, z2), argb, lineWidth);
        }

        public void drawLines(@NotNull Collection<Line> lines, int argb) {
            for (Line line : lines) {
                this.drawLine(line.start(), line.end(), argb, line.thickness());
            }
        }

        public void drawBoxOutline(@NotNull AABB box, int argb, float lineWidth) {
            double x1 = box.minX, y1 = box.minY, z1 = box.minZ;
            double x2 = box.maxX, y2 = box.maxY, z2 = box.maxZ;
            // Bottom rectangle
            this.drawLine(x1, y1, z1, x2, y1, z1, argb, lineWidth);
            this.drawLine(x2, y1, z1, x2, y1, z2, argb, lineWidth);
            this.drawLine(x2, y1, z2, x1, y1, z2, argb, lineWidth);
            this.drawLine(x1, y1, z2, x1, y1, z1, argb, lineWidth);
            // Top rectangle
            this.drawLine(x1, y2, z1, x2, y2, z1, argb, lineWidth);
            this.drawLine(x2, y2, z1, x2, y2, z2, argb, lineWidth);
            this.drawLine(x2, y2, z2, x1, y2, z2, argb, lineWidth);
            this.drawLine(x1, y2, z2, x1, y2, z1, argb, lineWidth);
            // Vertical edges
            this.drawLine(x1, y1, z1, x1, y2, z1, argb, lineWidth);
            this.drawLine(x2, y1, z1, x2, y2, z1, argb, lineWidth);
            this.drawLine(x2, y1, z2, x2, y2, z2, argb, lineWidth);
            this.drawLine(x1, y1, z2, x1, y2, z2, argb, lineWidth);
        }

        public void drawBoxOutline(@NotNull AABB box, int argb) {
            this.drawBoxOutline(box, argb, this.defaultLineWidth);
        }

        public void drawBlockOutline(@NotNull BlockPos pos, int argb, float lineWidth) {
            this.drawBoxOutline(new AABB(pos), argb, lineWidth);
        }

        public void drawMergedBoxesOutline(@NotNull List<AABB> boxes, int argb, float lineWidth) {
            for (Line line : OutlineUtil.extractOutline(boxes)) {
                this.drawLine(line.start(), line.end(), argb, lineWidth);
            }
        }

        public void drawShapeOutline(@NotNull BlockPos origin, @NotNull VoxelShape shape, int argb, float lineWidth) {
            this.batch.shapes.add(new ShapeOutlineEntry(origin.immutable(), shape, argb, lineWidth, ((argb >>> 24) & 0xFF) < 255));
        }

        public void drawFilledQuad(@NotNull Vec3 p1, @NotNull Vec3 p2, @NotNull Vec3 p3, @NotNull Vec3 p4, int argb) {
            this.batch.quads.add(new ColoredQuad(p1, p2, p3, p4, argb));
        }

        public void drawFilledBox(@NotNull AABB box, int argb) {
            double x1 = box.minX, y1 = box.minY, z1 = box.minZ;
            double x2 = box.maxX, y2 = box.maxY, z2 = box.maxZ;
            // Down (-Y)
            this.drawFilledQuad(new Vec3(x1, y1, z1), new Vec3(x2, y1, z1), new Vec3(x2, y1, z2), new Vec3(x1, y1, z2), argb);
            // Up (+Y)
            this.drawFilledQuad(new Vec3(x1, y2, z2), new Vec3(x2, y2, z2), new Vec3(x2, y2, z1), new Vec3(x1, y2, z1), argb);
            // North (-Z)
            this.drawFilledQuad(new Vec3(x1, y1, z1), new Vec3(x1, y2, z1), new Vec3(x2, y2, z1), new Vec3(x2, y1, z1), argb);
            // South (+Z)
            this.drawFilledQuad(new Vec3(x2, y1, z2), new Vec3(x2, y2, z2), new Vec3(x1, y2, z2), new Vec3(x1, y1, z2), argb);
            // West (-X)
            this.drawFilledQuad(new Vec3(x1, y1, z2), new Vec3(x1, y2, z2), new Vec3(x1, y2, z1), new Vec3(x1, y1, z1), argb);
            // East (+X)
            this.drawFilledQuad(new Vec3(x2, y1, z1), new Vec3(x2, y2, z1), new Vec3(x2, y2, z2), new Vec3(x2, y1, z2), argb);
        }

        public void submitCustom(@NotNull RenderType renderType, @NotNull BiConsumer<PoseStack.Pose, VertexConsumer> drawer) {
            this.batch.customEntries.add(new CustomEntry(renderType, drawer));
        }
    }

    private static final class FrameBatch {
        final List<ColoredLine> lines = new ArrayList<>();
        final List<ColoredLine> translucentLines = new ArrayList<>();
        final List<ColoredQuad> quads = new ArrayList<>();
        final List<ShapeOutlineEntry> shapes = new ArrayList<>();
        final List<CustomEntry> customEntries = new ArrayList<>();

        boolean isEmpty() {
            return lines.isEmpty() && translucentLines.isEmpty() && quads.isEmpty() && shapes.isEmpty() && customEntries.isEmpty();
        }
    }

    private record ColoredLine(Vec3 start, Vec3 end, int argb, float width) {
    }

    private record ColoredQuad(Vec3 p1, Vec3 p2, Vec3 p3, Vec3 p4, int argb) {
    }

    private record ShapeOutlineEntry(BlockPos origin, VoxelShape shape, int argb, float width, boolean translucent) {
    }

    private record CustomEntry(RenderType renderType, BiConsumer<PoseStack.Pose, VertexConsumer> drawer) {
    }
}
