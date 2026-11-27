package me.mimic.ttrpg.core;

import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.configs.PluginConfig;
import me.mimic.ttrpg.core.riding.RiderView;
import me.mimic.ttrpg.localization.Localization;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.Controllable;
import net.citizensnpcs.trait.HologramTrait;
import net.citizensnpcs.trait.LookClose;
import net.citizensnpcs.util.NMS;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Players riding NPCs. This replaces Citizens' Controllable trait, which moves NPCs sideways at full speed
// right away but forwards at half speed after a slow start, and not backwards at all.
//
// Each tick, the rider's keys (forward, back, left, right, sprint, jump) move the NPC at the same speed in
// every direction, speeding up and slowing down smoothly; the NPC's body faces where the rider looks and its
// head looks where they look, up and down included (its look-close is paused meanwhile), and sneaking gets off. Only one player can ride an NPC at a time.
//
// The rider sees through the NPC's eyes, more or less: sitting on its head, a full-size player's eyes would
// be about 3.4 blocks up, inside the ceiling of most rooms. So while riding:
//   - the rider is shrunk (scale attribute) so their eyes are just above the NPC's head and helmet,
//     about 2.1 blocks up;
//   - with ProtocolLib, the rider's client believes it's a spectator (see SpectatorRiderView): its camera
//     sees through the blocks it's in, so a ceiling right above the NPC doesn't block the view, and it
//     doesn't draw the hotbar and bars;
//   - the rider is invisible, and a riding symbol (RIDDEN_TAG in the messages file) floats above the NPC,
//     so everyone else can see it's being ridden.
// All of this is undone when the rider gets off, logs out, or the plugin stops; the size and the
// invisibility left by a crash are removed when the player next joins.
public final class NpcRiding {

    // How quickly the NPC reaches the speed the rider asks for (share of the difference made up each tick).
    private static final double ACCELERATION = 0.3;
    // The upwards speed of a jump, enough to climb one block.
    private static final double JUMP_VELOCITY = 0.42;
    // The rider's size for each unit of the NPC's size, so their eyes are just above its head (see shrink).
    private static final double RIDER_SCALE_PER_NPC_SCALE = 0.3;
    // How far above the rider the riding symbol floats: above the NPC's name.
    private static final float TAG_HEIGHT = 0.45f;
    // The smallest scale Minecraft allows.
    private static final double MIN_SCALE = 0.0625;
    // How often (ticks) the rider's view (spectator camera) is sent again,
    // in case the server sent their real game mode in between.
    private static final int VIEW_REFRESH_TICKS = 10;

    private static final Map<UUID, Ride> rides = new HashMap<>();
    private static RiderView view = RiderView.NONE;
    private static BukkitTask task;
    private static int ticks = 0;

    private NpcRiding() {}

    private static final class Ride {
        final NPC npc;
        // The NPC's horizontal speed, kept here rather than read back from the entity, which loses
        // speed to ground friction every tick.
        double velocityX, velocityZ;
        // The riding symbol shown above the NPC.
        TextDisplay tag;
        // Whether the NPC turned to look at nearby players before being ridden, to turn it back on.
        boolean lookedCloseBefore;

        Ride(NPC npc) {
            this.npc = npc;
        }
    }

    public enum Result { MOUNTED, NOT_SPAWNED, ALREADY_RIDDEN }

    // Named modifiers: being named, the ones left by a crash can be found and removed.
    private static NamespacedKey riderScaleKey() {
        return new NamespacedKey(TTRPG.getInstance(), "riding_scale");
    }

    // With ProtocolLib, how riders see while riding (see SpectatorRiderView).
    public static void setView(RiderView riderView) {
        view = riderView;
    }

    private static PluginConfig config() {
        return (PluginConfig) TTRPG.getInstance().getConfig("config");
    }

    public static Result mount(Player player, NPC npc) {
        if(!npc.isSpawned())
            return Result.NOT_SPAWNED;
        Entity entity = npc.getEntity();
        boolean someoneElse = entity.getPassengers().stream().anyMatch(passenger -> !passenger.equals(player))
                || rides.entrySet().stream().anyMatch(e -> e.getValue().npc.equals(npc) && !e.getKey().equals(player.getUniqueId()));
        if(someoneElse)
            return Result.ALREADY_RIDDEN;

        dismount(player);

        // Citizens' own riding would move the NPC too, and let a second player on.
        disableCitizensRiding(npc);
        npc.getNavigator().cancelNavigation();

        if(!entity.addPassenger(player))
            return Result.NOT_SPAWNED;

        Ride ride = new Ride(npc);
        rides.put(player.getUniqueId(), ride);
        shrink(player, npc);
        setInvisible(player, true);
        ride.tag = spawnTag(player);
        pauseLookClose(ride);
        view.start(player);

        if(task == null)
            task = Bukkit.getScheduler().runTaskTimer(TTRPG.getInstance(), NpcRiding::tick, 1, 1);
        return Result.MOUNTED;
    }

    public static boolean isRiding(Player player) {
        return rides.containsKey(player.getUniqueId());
    }

    public static boolean isRidden(NPC npc) {
        return rides.values().stream().anyMatch(ride -> ride.npc.equals(npc));
    }

    // Turns off Citizens' Controllable trait, which this replaces: NPCs mounted with an older version
    // of the plugin still have it on, and it would let players ride them with Citizens' controls.
    public static void disableCitizensRiding(NPC npc) {
        Controllable controllable = npc.getTraitNullable(Controllable.class);
        if(controllable != null && controllable.isEnabled())
            controllable.setEnabled(false);
    }

    // Gets the player off their NPC, back to normal, at the NPC's feet: the NPC fits there,
    // so the player does too, instead of standing up inside the ceiling.
    public static void dismount(Player player) {
        Ride ride = rides.remove(player.getUniqueId());
        if(ride == null)
            return;

        Entity vehicle = ride.npc.isSpawned() ? ride.npc.getEntity() : null;
        if(vehicle != null)
            vehicle.removePassenger(player);

        restoreSize(player);
        setInvisible(player, false);
        removeTag(ride);
        resumeLookClose(ride);
        view.stop(player);

        if(vehicle != null && player.isOnline() && !player.isDead()) {
            Location feet = vehicle.getLocation();
            feet.setYaw(player.getLocation().getYaw());
            feet.setPitch(player.getLocation().getPitch());
            player.teleport(feet, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
        stopTaskIfIdle();
    }

    // Gets everyone off, when the plugin shuts down.
    public static void dismountAll() {
        for(UUID uuid : new ArrayList<>(rides.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if(player != null)
                dismount(player);
        }
        rides.clear();
        stopTaskIfIdle();
    }

    // Removes what riding left on a player who was riding when the server stopped or crashed:
    // the shrinking, and the invisibility.
    public static void cleanUp(Player player) {
        if(isRiding(player))
            return;
        restoreSize(player);
        setInvisible(player, false);
    }

    // ---- Sizes ----

    private static void restoreSize(Player player) {
        removeModifier(player, riderScaleKey());
    }

    // Shrinks the rider so that their eyes are just above the NPC's head.
    // The rider sits on top of the NPC's hitbox (1.8 x its scale); their feet are 0.6 x their own scale below
    // that seat, and their eyes 1.62 x their scale above their feet, so the eyes are at 1.8 x npc + 1.02 x rider.
    // The NPC's head is drawn up to about 1.9 x its scale (the model is taller than the hitbox), and a helmet
    // about 1.93 x, so a rider of 0.3 x the NPC's scale has their eyes at about 2.1 x the NPC's scale: clear of
    // the head and its helmet. A ceiling right above doesn't matter: the rider's camera sees through blocks.
    private static void shrink(Player player, NPC npc) {
        double target = Math.max(MIN_SCALE, RIDER_SCALE_PER_NPC_SCALE * scaleOf(npc.getEntity()));
        setScale(player, riderScaleKey(), target);
    }

    // Gives the entity this scale with a named modifier, whatever its scale is otherwise.
    private static void setScale(LivingEntity entity, NamespacedKey key, double target) {
        AttributeInstance scale = entity.getAttribute(Attribute.SCALE);
        if(scale == null)
            return;
        removeModifier(entity, key);
        double current = scale.getValue();
        if(current <= 0)
            return;
        // MULTIPLY_SCALAR_1 multiplies the scale by (1 + amount).
        scale.addModifier(new AttributeModifier(key, target / current - 1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
    }

    private static void removeModifier(LivingEntity entity, NamespacedKey key) {
        AttributeInstance scale = entity.getAttribute(Attribute.SCALE);
        if(scale == null)
            return;
        for(AttributeModifier modifier : new ArrayList<>(scale.getModifiers()))
            if(key.equals(modifier.getKey()))
                scale.removeModifier(modifier);
    }

    // The scale of an entity (NPCs are made 0.9 to 1.1 times normal size), 1 if it has none.
    private static double scaleOf(Entity entity) {
        if(entity instanceof LivingEntity living) {
            AttributeInstance scale = living.getAttribute(Attribute.SCALE);
            if(scale != null)
                return scale.getValue();
        }
        return 1;
    }

    // ---- Looks ----

    // The rider is invisible to everyone, without potion particles or a potion icon. Only that exact effect
    // is removed afterwards, so it can be told apart from a real invisibility potion left after a crash.
    private static void setInvisible(Player player, boolean invisible) {
        if(invisible) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false, false));
            return;
        }
        PotionEffect effect = player.getPotionEffect(PotionEffectType.INVISIBILITY);
        if(effect != null && effect.isInfinite() && !effect.hasParticles() && !effect.hasIcon())
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
    }

    // The riding symbol: a text display riding on the rider, so the client moves it with the NPC every frame
    // (a Citizens hologram line, moved by the server every few ticks, lags behind, e.g. when falling).
    // It floats above the NPC's name, the rider doesn't see it, and it isn't saved with the world.
    private static TextDisplay spawnTag(Player rider) {
        TextDisplay tag = rider.getWorld().spawn(rider.getLocation(), TextDisplay.class, display -> {
            display.setPersistent(false);
            display.setText(Localization.RIDDEN_TAG.format());
            display.setBillboard(Display.Billboard.CENTER);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            display.setShadowed(true);
            display.setTransformation(new Transformation(new Vector3f(0, TAG_HEIGHT, 0), new AxisAngle4f(),
                    new Vector3f(1, 1, 1), new AxisAngle4f()));
        });
        rider.hideEntity(TTRPG.getInstance(), tag);
        rider.addPassenger(tag);
        return tag;
    }

    private static void removeTag(Ride ride) {
        if(ride.tag != null && ride.tag.isValid())
            ride.tag.remove();
        ride.tag = null;
    }

    // Removes a riding symbol shown as a Citizens hologram line, as version 1.3.1 did. Hologram lines are
    // saved by Citizens, so this is done when NPCs spawn, for a symbol left by a crash.
    public static void removeRiddenTag(NPC npc) {
        HologramTrait hologram = npc.getTraitNullable(HologramTrait.class);
        if(hologram == null)
            return;
        // Compared without colours, in case Citizens stores the line's colour codes differently.
        String tag = plain(Localization.RIDDEN_TAG.format());
        List<String> lines = hologram.getLines();
        for(int i = lines.size() - 1; i >= 0; i--)
            if(tag.equals(plain(lines.get(i))))
                hologram.removeLine(i);
    }

    private static String plain(String text) {
        String stripped = org.bukkit.ChatColor.stripColor(org.bukkit.ChatColor.translateAlternateColorCodes('&', text));
        return (stripped == null) ? "" : stripped.trim();
    }

    // ---- Every tick ----

    private static void stopTaskIfIdle() {
        if(rides.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    private static void tick() {
        ticks++;
        for(Map.Entry<UUID, Ride> entry : new ArrayList<>(rides.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Ride ride = entry.getValue();
            if(player == null) {
                rides.remove(entry.getKey());
                continue;
            }
            // Got off (sneaking, dying, teleporting...) or the NPC is gone.
            if(!ride.npc.isSpawned() || player.isDead() || !ride.npc.getEntity().getPassengers().contains(player)) {
                dismount(player);
                continue;
            }
            Input input = player.getCurrentInput();
            if(input.isSneak()) {
                dismount(player);
                continue;
            }

            Entity entity = ride.npc.getEntity();
            // One rider per NPC, whatever tried to add another.
            for(Entity passenger : new ArrayList<>(entity.getPassengers()))
                if(!passenger.equals(player))
                    entity.removePassenger(passenger);
            if(ticks % VIEW_REFRESH_TICKS == 0)
                view.refresh(player);
            // The symbol got off the rider (e.g. it was removed): put a new one on.
            if(ride.tag == null || !ride.tag.isValid() || !player.getPassengers().contains(ride.tag)) {
                removeTag(ride);
                ride.tag = spawnTag(player);
            }

            move(ride, player, input);
        }
        stopTaskIfIdle();
    }

    private static void move(Ride ride, Player player, Input input) {
        Entity entity = ride.npc.getEntity();
        float yaw = player.getLocation().getYaw();

        // The direction the keys ask for, relative to where the rider looks. Diagonals aren't faster.
        double forward = (input.isForward() ? 1 : 0) - (input.isBackward() ? 1 : 0);
        double left = (input.isLeft() ? 1 : 0) - (input.isRight() ? 1 : 0);
        double radians = Math.toRadians(yaw);
        Vector wanted = new Vector(-Math.sin(radians), 0, Math.cos(radians)).multiply(forward)
                .add(new Vector(Math.cos(radians), 0, Math.sin(radians)).multiply(left));
        if(wanted.lengthSquared() > 0)
            wanted.normalize().multiply(input.isSprint() ? config().getRidingSprintSpeed() : config().getRidingSpeed());

        ride.velocityX += (wanted.getX() - ride.velocityX) * ACCELERATION;
        ride.velocityZ += (wanted.getZ() - ride.velocityZ) * ACCELERATION;

        double velocityY = entity.getVelocity().getY();
        if(input.isJump() && entity.isOnGround())
            velocityY = JUMP_VELOCITY;

        entity.setVelocity(new Vector(ride.velocityX, velocityY, ride.velocityZ));
        turn(entity, yaw, player.getLocation().getPitch());
    }

    // Turns the NPC's body and head to the rider's yaw, and tilts its head to the rider's pitch.
    // On a player NPC, the pitch is the head's, but the head has its own yaw, which Bukkit's setRotation
    // doesn't change, so Citizens turns it.
    private static boolean citizensTurnFailed = false;

    private static void turn(Entity entity, float yaw, float pitch) {
        entity.setRotation(yaw, pitch);
        if(citizensTurnFailed)
            return;
        try {
            NMS.setHeadAndBodyYaw(entity, yaw);
        }
        catch(Throwable e) {
            // A Citizens version without it: the body still turns.
            citizensTurnFailed = true;
            TTRPG.getInstance().getLogger().warning("Could not turn the heads of ridden NPCs: " + e);
        }
    }

    // While ridden, the NPC doesn't turn to look at nearby players: its head follows its rider.
    private static void pauseLookClose(Ride ride) {
        LookClose lookClose = ride.npc.getTraitNullable(LookClose.class);
        ride.lookedCloseBefore = lookClose != null && lookClose.isEnabled();
        if(ride.lookedCloseBefore)
            lookClose.lookClose(false);
    }

    private static void resumeLookClose(Ride ride) {
        LookClose lookClose = ride.npc.getTraitNullable(LookClose.class);
        if(ride.lookedCloseBefore && lookClose != null)
            lookClose.lookClose(true);
    }
}
