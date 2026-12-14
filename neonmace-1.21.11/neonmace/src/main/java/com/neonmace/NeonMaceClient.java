package com.neonmace;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;

public class NeonMaceClient implements ClientModInitializer {
    private static boolean enabled = false;
    private static boolean stunSlam = true;
    private static double windowSeconds = 2.5; // 2.0 - 3.0

    private enum State { IDLE, STUNNED }
    private static State state = State.IDLE;
    private static long stunExpiresAt = 0;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("neonmace")
                .executes(ctx -> {
                    enabled = !enabled;
                    state = State.IDLE;
                    ctx.getSource().sendFeedback(Text.literal("NeonMace " + (enabled ? "ON" : "OFF")));
                    return 1;
                })
                .then(ClientCommandManager.literal("stun").executes(ctx -> {
                    stunSlam = !stunSlam;
                    ctx.getSource().sendFeedback(Text.literal("Stun slam " + (stunSlam ? "ON" : "OFF")));
                    return 1;
                }))
                .then(ClientCommandManager.literal("time")
                    .then(ClientCommandManager.argument("seconds", DoubleArgumentType.doubleArg(2.0, 3.0))
                        .executes(ctx -> {
                            windowSeconds = DoubleArgumentType.getDouble(ctx, "seconds");
                            ctx.getSource().sendFeedback(Text.literal("Stun window: " + windowSeconds + "s"));
                            return 1;
                        })))));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!enabled || p == null || mc.interactionManager == null || mc.currentScreen != null) return;

        long now = System.currentTimeMillis();
        if (state == State.STUNNED && now > stunExpiresAt) state = State.IDLE;

        // Only act when the crosshair is actually on a living target.
        if (!(mc.targetedEntity instanceof LivingEntity target) || target == p || !target.isAlive()) return;

        // Wait for a full-strength swing.
        if (p.getAttackCooldownProgress(0.0f) < 0.9f) return;

        boolean falling = p.fallDistance > 1.5 && !p.isOnGround() && !p.isGliding();
        if (!falling) return;

        if (state == State.STUNNED) {
            int mace = findSlot(p, 0);
            if (mace != -1) {
                hit(mc, p, target, mace);
                state = State.IDLE;
            }
            return;
        }

        if (stunSlam && target.isBlocking()) {
            int stunner = findSlot(p, 1);          // axe first
            if (stunner == -1) stunner = findSlot(p, 2); // then sword
            if (stunner != -1 && findSlot(p, 0) != -1) {
                hit(mc, p, target, stunner);
                state = State.STUNNED;
                stunExpiresAt = now + (long) (windowSeconds * 1000);
                return;
            }
        }

        int mace = findSlot(p, 0);
        if (mace != -1) hit(mc, p, target, mace);
    }

    private static void hit(MinecraftClient mc, ClientPlayerEntity p, LivingEntity target, int slot) {
        p.getInventory().setSelectedSlot(slot);
        mc.interactionManager.attackEntity(p, target);
        p.swingHand(Hand.MAIN_HAND);
    }

    /** kind: 0 = mace, 1 = axe, 2 = sword. Returns hotbar slot or -1. */
    private static int findSlot(ClientPlayerEntity p, int kind) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            boolean ok = switch (kind) {
                case 0 -> s.isOf(Items.MACE);
                case 1 -> s.isIn(ItemTags.AXES);
                default -> s.isIn(ItemTags.SWORDS);
            };
            if (ok) return i;
        }
        return -1;
    }
}
