package dev.rtai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.rtai.content.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public class Renderers {
    private static float clock() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime() % 100000;
    }

    private static void block(Content.Def d, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (ModelRenderer.hasModel(d)) ModelRenderer.model(d, pose, buffers, light, overlay, ModelRenderer.Anim.idle(clock()));
        else ModelRenderer.cube(d, pose, buffers, light, overlay, (float) Math.max(0.0625, Math.min(1, d.num("height", 1))));
    }

    public static class Items extends BlockEntityWithoutLevelRenderer {
        public Items() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            if (stack.getItem() instanceof DynItem i) {
                Content.Def d = Content.CLIENT.slot("item", i.slot);
                if (d == null) return;
                pose.pushPose();
                ItemPose.apply(d, ctx, pose);
                if (ModelRenderer.hasModel(d)) ModelRenderer.model(d, pose, buffers, light, overlay, ModelRenderer.Anim.idle(clock()));
                else ModelRenderer.sprite(d, pose, buffers, light, overlay);
                pose.popPose();
            } else if (stack.getItem() instanceof DynBlockItem b) {
                Content.Def d = Content.CLIENT.slot("block", b.slot);
                if (d != null) block(d, pose, buffers, light, overlay);
            }
        }
    }

    public static class Blocks implements BlockEntityRenderer<DynBlockEntity> {
        @Override
        public void render(DynBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            if (be.getBlockState().getBlock() instanceof DynBlock b) {
                Content.Def d = Content.CLIENT.slot("block", b.slot);
                if (d != null) block(d, pose, buffers, light, overlay);
            }
        }

        @Override
        public int getViewDistance() { return 128; }
    }

    public static class Projectiles extends EntityRenderer<DynProjectile> {
        public Projectiles(EntityRendererProvider.Context ctx) { super(ctx); }

        @Override
        public void render(DynProjectile p, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            Content.Def d = p.def();
            if (d != null) {
                float scale = (float) Math.max(0.1, Math.min(10, d.num("scale", 1)));
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partial, p.yRotO, p.getYRot())));
                pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partial, p.xRotO, p.getXRot())));
                pose.scale(scale, scale, scale);
                pose.translate(0, -0.2, 0);
                var anim = ModelRenderer.Anim.idle(p.tickCount + partial);
                if (ModelRenderer.hasModel(d)) ModelRenderer.model(d, pose, buffers, 0xF000F0, OverlayTexture.NO_OVERLAY, anim);
                else {
                    pose.translate(-0.15, 0, -0.15);
                    pose.scale(0.3f, 0.3f, 0.3f);
                    ModelRenderer.cube(d, pose, buffers, 0xF000F0, OverlayTexture.NO_OVERLAY, 1);
                }
                pose.popPose();
            }
            super.render(p, yaw, partial, pose, buffers, light);
        }

        @Override
        @SuppressWarnings("deprecation")
        public ResourceLocation getTextureLocation(DynProjectile p) { return TextureAtlas.LOCATION_BLOCKS; }
    }

    public static class Mobs extends EntityRenderer<DynMob> {
        public Mobs(EntityRendererProvider.Context ctx) { super(ctx); }

        @Override
        public void render(DynMob mob, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            Content.Def d = mob.def();
            if (d != null && !mob.isInvisible()) {
                float body = Mth.rotLerp(partial, mob.yBodyRotO, mob.yBodyRot);
                float head = Mth.rotLerp(partial, mob.yHeadRotO, mob.yHeadRot);
                var anim = new ModelRenderer.Anim(mob.tickCount + partial, mob.walkAnimation.position(partial),
                        Math.min(1, mob.walkAnimation.speed(partial)), Mth.clamp(Mth.wrapDegrees(head - body), -75, 75),
                        Mth.lerp(partial, mob.xRotO, mob.getXRot()));
                int overlay = OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(mob.hurtTime > 0 || mob.deathTime > 0));
                float scale = (float) Math.max(0.1, Math.min(10, d.num("scale", 1)));
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(-body));
                if (mob.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (mob.deathTime + partial) * 6)));
                pose.scale(scale, scale, scale);
                if (ModelRenderer.hasModel(d)) ModelRenderer.model(d, pose, buffers, light, overlay, anim);
                else {
                    pose.translate(-0.5, 0, -0.5);
                    ModelRenderer.cube(d, pose, buffers, light, overlay, 1);
                }
                pose.popPose();
            }
            super.render(mob, yaw, partial, pose, buffers, light);
        }

        @Override
        @SuppressWarnings("deprecation")
        public ResourceLocation getTextureLocation(DynMob mob) { return TextureAtlas.LOCATION_BLOCKS; }
    }
}
