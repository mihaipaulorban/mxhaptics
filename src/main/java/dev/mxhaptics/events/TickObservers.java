package dev.mxhaptics.events;

import dev.mxhaptics.HapticEvent;
import dev.mxhaptics.HapticManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.item.component.BlocksAttacks;

import java.util.UUID;

/**
 * Client-tick observer for events without a clean native hook.
 *
 * 1. Damage taken: health or absorption decreased while the player is hurt.
 *    Works in singleplayer and on any server (including vanilla) because it
 *    only reads client-synced state.
 *
 * 2. Air bubble popped: the number of air-bubble icons drawn on the HUD
 *    (ceil(air * 10 / maxAir)) decreased.
 *
 * 3. Shield block (melee and projectiles): the server played the shield's
 *    block sound at the player's position while they are blocking.
 *
 * 4. Hotbar slot change: the selected slot changed (scroll or number keys).
 */
public final class TickObservers {

    private static final int SHIELD_GRACE_TICKS = 2;
    private static final double SHIELD_SOUND_RANGE_SQR = 4.0;

    private static UUID trackedPlayer;
    private static float lastHealth = -1.0f;
    private static float lastAbsorption = -1.0f;
    private static int lastBubbles = -1;
    private static int lastSlot = -1;
    private static int shieldTicks = 0;

    private TickObservers() {
    }

    public static void onEndTick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            reset();
            return;
        }

        // New world / new player / respawn: re-baseline without firing anything.
        if (trackedPlayer == null || !trackedPlayer.equals(player.getUUID())) {
            trackedPlayer = player.getUUID();
            lastHealth = player.getHealth();
            lastAbsorption = player.getAbsorptionAmount();
            lastBubbles = bubbles(player);
            lastSlot = player.getInventory().getSelectedSlot();
            shieldTicks = 0;
            return;
        }

        // --- Damage taken ------------------------------------------------
        float health = player.getHealth();
        float absorption = player.getAbsorptionAmount();
        boolean lostHealth = health < lastHealth - 1.0e-4f
                || absorption < lastAbsorption - 1.0e-4f;
        if (lostHealth && player.hurtTime > 0 && health > 0.0f && shieldTicks == 0) {
            HapticManager.trigger(HapticEvent.DAMAGE);
        }
        lastHealth = health;
        lastAbsorption = absorption;
        if (shieldTicks > 0) {
            shieldTicks--;
        }

        // --- Air bubbles -------------------------------------------------
        int bubbles = bubbles(player);
        if (lastBubbles >= 0 && bubbles < lastBubbles) {
            HapticManager.trigger(HapticEvent.AIR_BUBBLE);
        }
        lastBubbles = bubbles;

        // --- Hotbar slot change ------------------------------------------
        int slot = player.getInventory().getSelectedSlot();
        if (lastSlot >= 0 && slot != lastSlot) {
            HapticManager.trigger(HapticEvent.HOTBAR_CHANGE);
        }
        lastSlot = slot;
    }

    public static void onSound(ClientboundSoundPacket packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null
                || !player.isBlocking()
                || packet.getSource() != player.getSoundSource()
                || player.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) > SHIELD_SOUND_RANGE_SQR) {
            return;
        }
        BlocksAttacks shield = player.getUseItem().get(DataComponents.BLOCKS_ATTACKS);
        if (shield != null && shield.blockSound()
                .filter(sound -> sound.value().equals(packet.getSound().value()))
                .isPresent()) {
            shieldTicks = SHIELD_GRACE_TICKS;
            HapticManager.trigger(HapticEvent.SHIELD_BLOCK);
        }
    }

    /** Air-bubble icons drawn on the HUD (0-10), same formula the game uses. */
    private static int bubbles(LocalPlayer player) {
        int max = Math.max(1, player.getMaxAirSupply());
        int air = Math.max(0, Math.min(max, player.getAirSupply()));
        return (int) Math.ceil(air * 10.0 / max);
    }

    private static void reset() {
        trackedPlayer = null;
        lastHealth = -1.0f;
        lastAbsorption = -1.0f;
        lastBubbles = -1;
        lastSlot = -1;
        shieldTicks = 0;
    }
}
