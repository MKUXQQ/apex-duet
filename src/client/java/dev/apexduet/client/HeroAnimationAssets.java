package dev.apexduet.client;

import com.google.gson.JsonParser;
import dev.apexduet.client.HeroModelAssets.Bone;
import dev.apexduet.client.HeroModelAssets.HeroModel;
import dev.apexduet.hero.HeroModelPreference;
import dev.apexduet.hero.HeroActionCatalog;
import dev.apexduet.hero.HeroState;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads APHA v1 curves and selects source clips for a player's current movement. */
public final class HeroAnimationAssets {
    private static final Logger LOGGER = LoggerFactory.getLogger("Apex Duet Hero Animations");
    private static final int VERSION = 1;
    private static final int MAX_ASSET_BYTES = 32 * 1024 * 1024;
    private static final int MAX_BONES = 4096;
    private static final int MAX_TRACKS = 4096;
    private static final int MAX_KEYS = 2_000_000;
    private static final Map<String, Animation> CACHE = new HashMap<>();
    private static final Map<String, Boolean> MISSING = new HashMap<>();
    private static final java.util.Set<String> REPORTED = new java.util.HashSet<>();
    private static final Map<Player, Playback> PLAYBACK = new WeakHashMap<>();

    private HeroAnimationAssets() {}

    static void sampleIdle(HeroModel model, Matrix4f[] local) {
        Animation idle = loadIfPresent(model, "idle");
        if (idle != null) sample(idle, model, 0, local);
    }

    static void sampleNative(HeroModel model, String action, float time, Matrix4f[] local) {
        for (int i = 0; i < local.length; i++) {
            Bone b = model.bones().get(i);
            local[i].translationRotateScale(new Vector3f(b.x(), b.y(), b.z()),
                    new Quaternionf(b.qx(), b.qy(), b.qz(), b.qw()), new Vector3f(1));
        }
        Animation clip = loadIfPresent(model, action);
        if (clip != null) sample(clip, model, time, local);
    }

    static void tickGaits(Minecraft client) {
        if (client.level == null) return;
        for (Player player : client.level.players()) {
            Playback playback = PLAYBACK.get(player);
            if (playback != null) playback.tickGait(player);
        }
    }

    /** Applies the sampled source clip into bind-pose local matrices, if a matching clip exists. */
    public static void apply(HeroModel model, AvatarRenderState state, float partial, Matrix4f[] localMatrices,
                             Matrix4f[] blendScratch) {
        if (localMatrices.length != model.bones().size() || blendScratch.length != localMatrices.length) return;
        Player player = Minecraft.getInstance().level == null ? null
                : Minecraft.getInstance().level.getEntity(state.id) instanceof Player found ? found : null;
        if (player == null || player.isSpectator() || !player.isAlive()) return;

        Playback playback = PLAYBACK.computeIfAbsent(player, ignored -> new Playback());
        playback.tickGait(player);
        Animation selected = null;
        Animation blended = null;
        float time = 0;
        float blendedTime = 0;
        float blendWeight = 0;
        ZiplineSelection zipline = playback.zipline(player, model, partial);
        if (zipline != null) {
            selected = zipline.animation();
            time = zipline.time();
        }
        if (heroId(model.id()) == HeroState.PATHFINDER) {
            if (selected == null) {
                GrappleSelection grapple = playback.grapple(player, model, partial);
                if (grapple != null) {
                    selected = grapple.animation();
                    time = grapple.time();
                }
            }
        }
        HeroDemoActionClient.ActiveAction demo = HeroDemoActionClient.activeAction(player, partial);
        String demoAction = demo == null ? null : switch (demo.action()) {
            case ATTACK, HEAVY, KICK -> "melee";
            default -> null;
        };
        if (selected == null && demoAction != null) {
            selected = loadIfPresent(model, demoAction);
            if (selected != null) time = demo.time();
        }
        if (selected == null) {
            HeroModelPreference.ActionEvent event = HeroModelPreference.actionEvent(player);
            long gameTime = player.level().getGameTime();
            if (event.legend() == heroId(model.id()) && event.action() != HeroModelPreference.ACTION_NONE
                    && gameTime >= event.gameTime()) {
                String action = event.action() == HeroModelPreference.ACTION_ABILITY ? "ability" : "ultimate";
                Animation clip = loadIfPresent(model, action);
                long elapsedTicks = gameTime - event.gameTime();
                float eventTime = elapsedTicks * .05f + partial * .05f;
                if (clip != null && eventTime < clip.duration()) {
                    selected = clip;
                    time = eventTime;
                }
            }
        }
        if (selected == null) {
            String action = playback.update(player, state, model, partial);
            if (action == null) return;
            selected = loadIfPresent(model, action);
            if (selected == null && !action.equals("idle")) {
                playback.use("idle", player.tickCount);
                selected = loadIfPresent(model, "idle");
                action = "idle";
            }
            if (selected == null) return;
            if (selected.strideUnits > 0) {
                float phase = playback.gait.phase(partial, selected.strideUnits);
                time = phase * selected.duration();
                if (action.equals("walk") || action.equals("run") || action.equals("sprint")) {
                    DirectionMix direction = directionalMix(action, state.bodyRot,
                            player.getX() - player.xo, player.getZ() - player.zo);
                    Animation primary = loadIfPresent(model, direction.primary());
                    Animation secondary = direction.secondary() == null ? null
                            : loadIfPresent(model, direction.secondary());
                    if (primary != null) {
                        selected = primary;
                        time = phase * primary.duration();
                        if (secondary != null && direction.weight() > 0f) {
                            blended = secondary;
                            blendedTime = phase * secondary.duration();
                            blendWeight = direction.weight();
                        }
                    }
                }
            } else {
                time = playback.elapsed(player.tickCount, partial, action);
            }
        }
        if (selected.boneCount != localMatrices.length) {
            reportOnce("bone-count:" + selected.asset, "APHA skeleton count does not match model: " + selected.asset, null);
            return;
        }
        if (blended == null) sample(selected, model, time, localMatrices);
        else sampleBlend(selected, time, blended, blendedTime, blendWeight, model, localMatrices, blendScratch);
        if (zipline == null && !PathfinderCableClient.grappling(player))
            applyCarry(player, model, selected, time, localMatrices, blendScratch);
        playback.transition(selected.asset, player.tickCount + partial, localMatrices);
    }

    private static void applyCarry(Player player, HeroModel model, Animation selected, float time,
                                    Matrix4f[] pose, Matrix4f[] scratch) {
        String action = selected.action.replace("_left", "").replace("_right", "");
        if (!java.util.Set.of("idle", "walk", "run", "sprint", "crouch", "jump", "land").contains(action)) return;
        HeroActionCatalog.Weapon weapon = null;
        for (var candidate : HeroActionCatalog.Weapon.values())
            if (candidate.matches(player.getMainHandItem())) { weapon = candidate; break; }
        if (weapon == null) return;
        String kind = weapon.dual() ? "dual" : weapon == HeroActionCatalog.Weapon.GRAND_SLAM
                || weapon == HeroActionCatalog.Weapon.GREATSWORD || weapon == HeroActionCatalog.Weapon.RAIKIRI ? "bat" : "knife";
        String carryAction = action.equals("jump") || action.equals("land") ? "idle" : action;
        Animation carry = loadIfPresent(model, "carry_" + kind + "_" + carryAction);
        if (carry == null) return;
        float carryTime = action.equals("walk") || action.equals("run") || action.equals("sprint")
                ? time / selected.duration() * carry.duration() : time;
        applyCarryPose(model, carry, carryTime, pose, scratch);
    }

    private static void applyCarryPose(HeroModel model, Animation carry, float time, Matrix4f[] pose, Matrix4f[] scratch) {
        for (int i = 0; i < pose.length; i++) scratch[i].set(pose[i]);
        sample(carry, model, time, scratch);
        for (int i = 0; i < pose.length; i++) {
            String bone = model.bones().get(i).name();
            if (!(bone.startsWith("def_l_") || bone.startsWith("def_r_") || bone.startsWith("ja_l_propHand")
                    || bone.startsWith("ja_r_propHand")) || bone.contains("thigh") || bone.contains("knee")
                    || bone.contains("ankle") || bone.contains("ball") || bone.contains("toe")) continue;
            // Shared clips supply rotation; each hero retains its own limb lengths.
            pose[i].translationRotateScale(pose[i].getTranslation(new Vector3f()),
                    scratch[i].getUnnormalizedRotation(new Quaternionf()).normalize(), pose[i].getScale(new Vector3f()));
        }
    }

    static DirectionMix directionalMix(String action, float bodyYaw, double dx, double dz) {
        double yaw = Math.toRadians(bodyYaw);
        double forward = -dx * Math.sin(yaw) + dz * Math.cos(yaw);
        // Positive side is the player's right: at yaw 0 (facing +Z), right is -X.
        double side = -dx * Math.cos(yaw) - dz * Math.sin(yaw);
        if (Math.hypot(forward, side) < 1.0e-7) return new DirectionMix(action, null, 0f);

        double angle = Math.atan2(side, forward);
        if (Math.abs(angle) < 1.0e-6) return new DirectionMix(action, null, 0f);
        String left = action + "_left";
        String right = action + "_right";
        double halfPi = Math.PI * .5;
        if (angle < -halfPi) return new DirectionMix(left, right,
                (float)((-angle - halfPi) / Math.PI));
        if (angle < 0) return new DirectionMix(left, action,
                (float)((angle + halfPi) / halfPi));
        if (angle <= halfPi) return new DirectionMix(action, right,
                (float)(angle / halfPi));
        return new DirectionMix(right, left, (float)((angle - halfPi) / Math.PI));
    }

    record DirectionMix(String primary, String secondary, float weight) {}

    private static void sampleBlend(Animation first, float firstTime, Animation second, float secondTime,
                                    float weight, HeroModel model, Matrix4f[] output, Matrix4f[] scratch) {
        for (int i = 0; i < output.length; i++) scratch[i].set(output[i]);
        sample(first, model, firstTime, output);
        sample(second, model, secondTime, scratch);
        Vector3f firstPosition = new Vector3f(), secondPosition = new Vector3f();
        Vector3f firstScale = new Vector3f(), secondScale = new Vector3f();
        Quaternionf firstRotation = new Quaternionf(), secondRotation = new Quaternionf();
        for (int i = 0; i < output.length; i++) {
            Matrix4f a = output[i], b = scratch[i];
            a.getTranslation(firstPosition);
            b.getTranslation(secondPosition);
            a.getScale(firstScale);
            b.getScale(secondScale);
            a.getUnnormalizedRotation(firstRotation).normalize();
            b.getUnnormalizedRotation(secondRotation).normalize();
            firstPosition.lerp(secondPosition, weight);
            firstScale.lerp(secondScale, weight);
            firstRotation.slerp(secondRotation, weight).normalize();
            a.translationRotateScale(firstPosition, firstRotation, firstScale);
        }
    }

    private static int heroId(String modelId) {
        return switch (modelId) {
            case "mad_maggie" -> HeroState.MAGGIE;
            case "vantage" -> HeroState.VANTAGE;
            case "octane" -> HeroState.OCTANE;
            case "pathfinder" -> HeroState.PATHFINDER;
            default -> HeroState.NONE;
        };
    }

    private static Animation loadIfPresent(HeroModel model, String action) {
        String key = model.id() + ":" + action;
        synchronized (CACHE) {
            Animation cached = CACHE.get(key);
            if (cached != null) return cached;
            if (Boolean.TRUE.equals(MISSING.get(key))) return null;
            String resource = "/assets/apexduet/animations/hero_" + model.id() + "_" + action + ".bin";
            try {
                Animation loaded = read(resource, model.id(), action);
                CACHE.put(key, loaded);
                return loaded;
            } catch (IOException | RuntimeException failure) {
                MISSING.put(key, true);
                String message = failure.getMessage();
                if (message == null || !message.startsWith("Missing APHA animation"))
                    reportOnce("load:" + key, "Unable to load APHA animation " + resource, failure);
                return null;
            }
        }
    }

    private static Animation read(String resource, String hero, String action) throws IOException {
        byte[] data;
        try (InputStream input = HeroAnimationAssets.class.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing APHA animation " + resource);
            data = input.readNBytes(MAX_ASSET_BYTES + 1);
        }
        if (data.length > MAX_ASSET_BYTES) throw new IOException("APHA animation exceeds size limit: " + resource);
        try (var in = new java.io.DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readInt() != 0x41504841) throw new IOException("Invalid APHA magic: " + resource);
            int version = in.readInt();
            if (version != VERSION) throw new IOException("Unsupported APHA version " + version + ": " + resource);
            String fileHero = readString(in, resource);
            String fileAction = readString(in, resource);
            String sourceSequence = readString(in, resource);
            if (!hero.equals(fileHero) || !action.equals(fileAction) || sourceSequence.isBlank())
                throw new IOException("APHA identity mismatch: " + resource);
            float fps = finite(in.readFloat(), "fps", resource);
            long lastFrameLong = Integer.toUnsignedLong(in.readInt());
            int loopFlag = in.readUnsignedByte();
            int sourceMode = in.readUnsignedByte();
            int interpolation = in.readUnsignedByte();
            int reserved = in.readUnsignedByte();
            int boneCount = in.readUnsignedShort();
            int trackCount = in.readUnsignedShort();
            if (fps <= 0 || lastFrameLong > Integer.MAX_VALUE || loopFlag > 1 || sourceMode > 1
                    || interpolation != 1 || reserved != 0 || boneCount == 0 || boneCount > MAX_BONES
                    || trackCount > boneCount || trackCount > MAX_TRACKS)
                throw new IOException("Invalid APHA header values: " + resource);
            int lastFrame = (int) lastFrameLong;
            Track[] tracks = new Track[boneCount];
            for (int index = 0; index < trackCount; index++) {
                int bone = in.readUnsignedShort();
                int mask = in.readUnsignedByte();
                if (bone >= boneCount || mask == 0 || (mask & ~7) != 0 || tracks[bone] != null)
                    throw new IOException("Invalid or duplicate APHA track bone: " + resource);
                Channel position = (mask & 1) != 0 ? readChannel(in, 3, lastFrame, resource) : null;
                Channel rotation = (mask & 2) != 0 ? readChannel(in, 4, lastFrame, resource) : null;
                Channel scale = (mask & 4) != 0 ? readChannel(in, 3, lastFrame, resource) : null;
                if (rotation != null) validateQuaternions(rotation, resource);
                tracks[bone] = new Track(position, rotation, scale);
            }
            if (in.read() != -1) throw new IOException("Trailing bytes in APHA resource: " + resource);
            float stride = switch (action) {
                case "walk", "walk_left", "walk_right", "run", "run_left", "run_right",
                        "sprint", "sprint_left", "sprint_right"
                        -> strideUnits(hero, action);
                default -> 0f;
            };
            return new Animation(resource, action, fps, lastFrame, loopFlag != 0, sourceMode == 1, boneCount, tracks, stride);
        } catch (EOFException truncated) {
            throw new IOException("Truncated APHA animation: " + resource, truncated);
        }
    }

    private static Channel readChannel(java.io.DataInputStream in, int components, int lastFrame,
                                      String resource) throws IOException {
        long countLong = Integer.toUnsignedLong(in.readInt());
        if (countLong == 0 || countLong > MAX_KEYS) throw new IOException("Invalid APHA key count: " + resource);
        int count = (int) countLong;
        long bytes = countLong * (4L + 4L * components);
        if (bytes > in.available()) throw new EOFException("Truncated APHA channel: " + resource);
        int[] frames = new int[count];
        float[][] values = new float[count][components];
        int previous = -1;
        for (int key = 0; key < count; key++) {
            long frameLong = Integer.toUnsignedLong(in.readInt());
            if (frameLong > lastFrame || frameLong <= previous)
                throw new IOException("Unordered or out-of-range APHA key frame: " + resource);
            frames[key] = (int) frameLong;
            previous = frames[key];
            for (int component = 0; component < components; component++)
                values[key][component] = finite(in.readFloat(), "curve value", resource);
        }
        return new Channel(frames, values);
    }

    private static void validateQuaternions(Channel channel, String resource) throws IOException {
        for (float[] value : channel.values) {
            float length = value[0] * value[0] + value[1] * value[1] + value[2] * value[2] + value[3] * value[3];
            if (length < 1.0e-10f) throw new IOException("Zero APHA quaternion: " + resource);
        }
    }

    private static String readString(java.io.DataInputStream in, String resource) throws IOException {
        int length = in.readUnsignedShort();
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated APHA string: " + resource);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException malformed) {
            throw new IOException("Invalid APHA UTF-8 string: " + resource, malformed);
        }
    }

    private static float finite(float value, String field, String resource) throws IOException {
        if (!Float.isFinite(value)) throw new IOException("Non-finite APHA " + field + ": " + resource);
        return value;
    }

    private static final class Strides {
        private static final Map<String, Float> BY_CLIP = read();

        private static Map<String, Float> read() {
            String path = "/assets/apexduet/animations/hero_animation_manifest.json";
            try (InputStream in = HeroAnimationAssets.class.getResourceAsStream(path)) {
                if (in == null) throw new IOException("Missing " + path);
                var manifest = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                Map<String, Float> result = new HashMap<>();
                for (var heroEntry : manifest.getAsJsonArray("heroes")) {
                    var hero = heroEntry.getAsJsonObject();
                    String heroId = hero.get("hero").getAsString();
                    for (var clipEntry : hero.getAsJsonArray("clips")) {
                        var clip = clipEntry.getAsJsonObject();
                        String action = clip.get("action").getAsString();
                        result.put(heroId + ":" + action, clip.get("source_root_displacement_removed").getAsFloat());
                    }
                }
                return Map.copyOf(result);
            } catch (IOException | RuntimeException failure) {
                reportOnce("stride-manifest", "Unable to read hero stride lengths from " + path, failure);
                return Map.of();
            }
        }
    }

    static float strideUnits(String hero, String action) throws IOException {
        Float stride = Strides.BY_CLIP.get(hero + ":" + action);
        if (stride == null || !Float.isFinite(stride) || stride <= 0)
            throw new IOException("Invalid source stride length for " + hero + "/" + action);
        return stride;
    }

    static boolean crouchInterrupts(String event, boolean grounded, boolean crouching) {
        return grounded && crouching && ("jump".equals(event) || "land".equals(event));
    }

    static boolean crouchSuppresses(String event, boolean crouching) {
        return crouching && ("jump".equals(event) || "land".equals(event));
    }

    static boolean crouchRequested(boolean renderStateCrouching, boolean shiftKeyDown) {
        // The local key is available before the server-authored render pose catches up.
        return renderStateCrouching || shiftKeyDown;
    }

    static float immediateMovement(double dx, double dz) {
        return (float)Math.clamp(Math.hypot(dx, dz) * 4.0, 0.0, 1.0);
    }

    private static void sample(Animation animation, HeroModel model, float time, Matrix4f[] localMatrices) {
        float period = (animation.lastFrame + 1.0f) / animation.fps;
        float sampleTime = animation.loop ? positiveModulo(time, period) : Math.clamp(time, 0, period);
        float frame = sampleTime * animation.fps;
        float[] t = new float[3], r = new float[4], s = new float[3];
        Vector3f translation = new Vector3f();
        Vector3f scale = new Vector3f();
        Quaternionf rotation = new Quaternionf();
        for (int index = 0; index < animation.tracks.length; index++) {
            Track track = animation.tracks[index];
            if (track == null) continue;
            Bone bind = model.bones().get(index);
            translation.set(bind.x(), bind.y(), bind.z());
            rotation.set(bind.qx(), bind.qy(), bind.qz(), bind.qw());
            scale.set(1, 1, 1);
            if (track.position != null) {
                track.position.sample(frame, animation.lastFrame, animation.loop, t);
                translation.add(t[0], t[1], t[2]);
            }
            if (track.rotation != null) {
                track.rotation.sample(frame, animation.lastFrame, animation.loop, r);
                Quaternionf delta = new Quaternionf(r[0], r[1], r[2], r[3]).normalize();
                rotation.mul(delta).normalize();
            }
            if (track.scale != null) {
                track.scale.sample(frame, animation.lastFrame, animation.loop, s);
                if (animation.additive) scale.add(s[0], s[1], s[2]);
                else scale.mul(s[0], s[1], s[2]);
            }
            localMatrices[index].translationRotateScale(translation, rotation, scale);
        }
    }

    private static float positiveModulo(float value, float divisor) {
        float result = value % divisor;
        return result < 0 ? result + divisor : result;
    }

    private static void reportOnce(String key, String message, Throwable error) {
        synchronized (REPORTED) {
            if (!REPORTED.add(key)) return;
        }
        if (error == null) LOGGER.warn(message); else LOGGER.warn(message, error);
    }

    private record Animation(String asset, String action, float fps, int lastFrame, boolean loop, boolean additive,
                             int boneCount, Track[] tracks, float strideUnits) {
        private float duration() { return (lastFrame + 1.0f) / fps; }
    }
    private record Track(Channel position, Channel rotation, Channel scale) {}

    private record Channel(int[] frames, float[][] values) {
        private void sample(float frame, int lastFrame, boolean loop, float[] out) {
            if (frames.length == 1) { System.arraycopy(values[0], 0, out, 0, out.length); return; }
            int first = frames[0], last = frames[frames.length - 1];
            int left, right;
            float sampleFrame = frame;
            if (sampleFrame < first) {
                if (loop) {
                    left = frames.length - 1; right = 0; sampleFrame += lastFrame + 1.0f;
                } else { System.arraycopy(values[0], 0, out, 0, out.length); return; }
            } else if (sampleFrame > last) {
                if (loop) { left = frames.length - 1; right = 0; }
                else { System.arraycopy(values[values.length - 1], 0, out, 0, out.length); return; }
            } else {
                int low = 0, high = frames.length - 1;
                while (low + 1 < high) {
                    int middle = (low + high) >>> 1;
                    if (frames[middle] <= sampleFrame) low = middle; else high = middle;
                }
                if (frames[low] == sampleFrame || low == high) {
                    System.arraycopy(values[low], 0, out, 0, out.length); return;
                }
                left = low; right = high;
            }
            float frameA = frames[left];
            float frameB = frames[right];
            if (loop && right == 0) {
                frameB += lastFrame + 1.0f;
                if (sampleFrame < frameA) sampleFrame += lastFrame + 1.0f;
            }
            float alpha = frameB == frameA ? 0 : Math.clamp((sampleFrame - frameA) / (frameB - frameA), 0, 1);
            if (out.length == 4) {
                Quaternionf a = new Quaternionf(values[left][0], values[left][1], values[left][2], values[left][3]).normalize();
                Quaternionf b = new Quaternionf(values[right][0], values[right][1], values[right][2], values[right][3]).normalize();
                a.slerp(b, alpha).normalize();
                out[0] = a.x;
                out[1] = a.y;
                out[2] = a.z;
                out[3] = a.w;
            } else {
                for (int component = 0; component < out.length; component++)
                    out[component] = values[left][component] + (values[right][component] - values[left][component]) * alpha;
            }
        }
    }

    /** Horizontal distance in model units, updated once per client world tick for each observed player. */
    static final class GaitClock {
        private int lastTick = Integer.MIN_VALUE;
        private double distance, tickDistance;
        private double anchorDistance, anchorPhase;
        private float stride;

        void advance(int tick, double dx, double dz, float entityScale) {
            if (tick == lastTick) return;
            lastTick = tick;
            distance += tickDistance;
            tickDistance = Math.hypot(dx, dz) / (HeroAvatarRenderer.MODEL_SCALE * entityScale);
        }

        float phase(float partial, float nextStride) {
            double at = distance + Math.clamp(partial, 0f, 1f) * tickDistance;
            if (stride != nextStride) {
                if (stride > 0) {
                    anchorPhase = (anchorPhase + (at - anchorDistance) / stride) % 1;
                    anchorDistance = at;
                } else {
                    anchorDistance = distance;
                }
                stride = nextStride;
            }
            return (float)((anchorPhase + (at - anchorDistance) / stride) % 1);
        }
    }

    private static final class Playback {
        private final GaitClock gait = new GaitClock();
        private boolean initialized;
        private boolean wasGrounded;
        private String event;
        private int eventStartTick;
        private String action;
        private int startTick;
        private boolean wasSwinging;
        private float lastSwing;
        private int sprintTick = -20;
        private boolean ziplineActive;
        private int ziplineMountTick;
        private String renderedClip;
        private float transitionTick;
        private Matrix4f[] lastPose, transitionFrom;

        private void transition(String clip, float tick, Matrix4f[] pose) {
            if (lastPose == null || lastPose.length != pose.length) {
                lastPose = new Matrix4f[pose.length]; transitionFrom = new Matrix4f[pose.length];
                for (int i = 0; i < pose.length; i++) {
                    lastPose[i] = new Matrix4f(pose[i]); transitionFrom[i] = new Matrix4f(pose[i]);
                }
                renderedClip = clip;
                return;
            }
            if (!clip.equals(renderedClip)) {
                for (int i = 0; i < pose.length; i++) transitionFrom[i].set(lastPose[i]);
                transitionTick = tick; renderedClip = clip;
            }
            float weight = Math.clamp((tick - transitionTick) / 2.5f, 0f, 1f);
            weight = weight * weight * (3f - 2f * weight);
            Vector3f position = new Vector3f(), scale = new Vector3f();
            Quaternionf rotation = new Quaternionf();
            for (int i = 0; i < pose.length; i++) {
                if (weight < 1f) {
                    transitionFrom[i].getTranslation(position).lerp(pose[i].getTranslation(new Vector3f()), weight);
                    transitionFrom[i].getScale(scale).lerp(pose[i].getScale(new Vector3f()), weight);
                    transitionFrom[i].getUnnormalizedRotation(rotation).normalize()
                            .slerp(pose[i].getUnnormalizedRotation(new Quaternionf()).normalize(), weight);
                    pose[i].translationRotateScale(position, rotation, scale);
                }
                lastPose[i].set(pose[i]);
            }
        }

        private void tickGait(Player player) {
            boolean onFoot = player.onGround() && !player.isPassenger();
            gait.advance(player.tickCount, onFoot ? player.getX() - player.xo : 0,
                    onFoot ? player.getZ() - player.zo : 0, player.getScale());
        }

        private String update(Player player, HumanoidRenderState state, HeroModel model, float partial) {
            boolean grounded = player.onGround();
            boolean sprinting = player.isSprinting();
            boolean crouching = crouchRequested(state.isCrouching, player.isShiftKeyDown());
            if (sprinting) sprintTick = player.tickCount;
            if (!initialized) {
                initialized = true;
                wasGrounded = grounded;
            } else if (wasGrounded && !grounded) {
                event = "jump";
                eventStartTick = player.tickCount;
            } else if (!wasGrounded && grounded) {
                event = "land";
                eventStartTick = player.tickCount;
            }
            wasGrounded = grounded;

            var swing = player.getCurrentSwing();
            boolean swinging = player.isSwinging() && swing != null && swing.hand() == InteractionHand.MAIN_HAND;
            float swingProgress = player.getSwingAnimation(partial);
            if (swinging && (!wasSwinging || swingProgress < lastSwing)) {
                event = "melee";
                eventStartTick = player.tickCount;
            }
            wasSwinging = swinging;
            lastSwing = swingProgress;

            if (crouchInterrupts(event, grounded, crouching)) event = null;
            if (event != null && !crouchSuppresses(event, crouching)) {
                Animation clip = loadIfPresent(model, event);
                if (clip != null) {
                    if (event.equals("jump") && !grounded) return event;
                    float eventTime = Math.max(0, (player.tickCount - eventStartTick + partial) * .05f);
                    if (!event.equals("jump") && eventTime < clip.duration()) return event;
                }
                event = null;
            }

            String next;
            float movement = immediateMovement(player.getX() - player.xo, player.getZ() - player.zo);
            if (crouching) {
                Animation slide = grounded ? loadIfPresent(model, "slide") : null;
                boolean continuingSlide = grounded && "slide".equals(action) && slide != null
                        && elapsed(player.tickCount, partial, action) < slide.duration();
                next = grounded && movement > .08f
                        && (player.tickCount - sprintTick <= 3 || continuingSlide) ? "slide" : "crouch";
            }
            else if (!grounded && loadIfPresent(model, "jump") != null) next = "jump";
            else if (player.isSprinting()) next = "sprint";
            else if (movement > .6f) next = "run";
            else if (movement > .015f) next = "walk";
            else next = "idle";
            if (!next.equals(action)) use(next, player.tickCount);
            return action;
        }

        private ZiplineSelection zipline(Player player, HeroModel model, float partial) {
            boolean active = HeroClient.pathfinderZiplineRiding(player);
            if (!active) {
                ziplineActive = false;
                return null;
            }
            if (!ziplineActive) {
                ziplineActive = true;
                ziplineMountTick = player.tickCount;
            }
            double horizontal = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
            boolean vertical = Math.abs(player.getDeltaMovement().y) > Math.max(.08, horizontal * .8);
            String mountAction = vertical ? "zipline_mount_vertical" : "zipline_mount";
            String idleAction = vertical ? "zipline_idle_vertical" : "zipline_idle";
            Animation mount = loadIfPresent(model, mountAction);
            float elapsed = Math.max(0, (player.tickCount - ziplineMountTick + partial) * .05f);
            if (mount != null && elapsed < mount.duration()) return new ZiplineSelection(mount, elapsed);
            Animation idle = loadIfPresent(model, idleAction);
            return idle == null ? null : new ZiplineSelection(idle, Math.max(0, elapsed - (mount == null ? 0 : mount.duration())));
        }

        private GrappleSelection grapple(Player player, HeroModel model, float partial) {
            if (!PathfinderCableClient.grappling(player)) return null;
            float age = PathfinderCableClient.grappleAge(player, partial);
            Animation fire = loadIfPresent(model, "ability");
            if (fire != null && age >= 0f && age < fire.duration())
                return new GrappleSelection(fire, age);
            Animation idle = loadIfPresent(model, "grapple_idle");
            return idle == null ? null : new GrappleSelection(idle,
                    Math.max(0, (player.tickCount + partial) * .05f));
        }

        private void use(String next, int tick) {
            if (!next.equals(action)) { action = next; startTick = tick; }
        }

        private float elapsed(int tick, float partial, String clip) {
            int clipStart = clip.equals(event) ? eventStartTick : startTick;
            return Math.max(0, (tick - clipStart + partial) * .05f);
        }
    }

    private record GrappleSelection(Animation animation, float time) {}

    private record ZiplineSelection(Animation animation, float time) {}
}
