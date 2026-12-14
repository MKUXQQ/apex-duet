package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.HeroState;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;

/** Reads and caches the baked, skinned APHM v1 hero meshes. */
public final class HeroModelAssets {
    private static final int VERSION = 1;
    private static final int MAX_ASSET_BYTES = 128 * 1024 * 1024;
    private static final int MAX_BONES = 4096;
    private static final int MAX_MESHES = 4096;
    private static final int MAX_VERTICES_PER_MESH = 2_000_000;
    private static final int MAX_INDICES_PER_MESH = 12_000_000;
    private static final Map<String, HeroModel> CACHE = new HashMap<>();

    private HeroModelAssets() {}

    /** Loads one of pathfinder, mad_maggie, vantage, or octane; successful loads are cached. */
    public static synchronized HeroModel load(String heroId) throws IOException {
        if (!isSupported(heroId)) throw new IOException("Unknown baked Apex hero id: " + heroId);
        HeroModel cached = CACHE.get(heroId);
        if (cached != null) return cached;
        HeroModel loaded = read(heroId);
        CACHE.put(heroId, loaded);
        return loaded;
    }

    /** Maps the mod's selected legend to the corresponding baked original model. */
    public static HeroModel forLegend(int legend) throws IOException {
        return load(switch (legend) {
            case HeroState.PATHFINDER -> "pathfinder";
            case HeroState.MAGGIE -> "mad_maggie";
            case HeroState.VANTAGE -> "vantage";
            case HeroState.OCTANE -> "octane";
            default -> throw new IOException("Unsupported selected legend id: " + legend);
        });
    }

    private static boolean isSupported(String heroId) {
        return "pathfinder".equals(heroId) || "mad_maggie".equals(heroId)
                || "vantage".equals(heroId) || "octane".equals(heroId)
                || "pathfinder_zipline_stand".equals(heroId) || "pathfinder_zipline_gun".equals(heroId)
                || "pathfinder_grapple_hook".equals(heroId) || "pathfinder_grapple_bolt".equals(heroId)
                || "pathfinder_grapple_launcher".equals(heroId)
                || "pathfinder_zipline_view".equals(heroId);
    }

    private static HeroModel read(String heroId) throws IOException {
        String resource = "/assets/apexduet/geometry/hero_" + heroId + ".bin";
        byte[] bytes;
        try (InputStream input = HeroModelAssets.class.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing hero model resource: " + resource);
            bytes = input.readNBytes(MAX_ASSET_BYTES + 1);
        }
        if (bytes.length > MAX_ASSET_BYTES) throw new IOException("Hero model resource exceeds size limit: " + resource);

        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != 0x4150484d) throw new IOException("Invalid APHM magic: " + resource);
            int version = in.readInt();
            if (version != VERSION) throw new IOException("Unsupported APHM version " + version + ": " + resource);
            String fileHero = readString(in, resource);
            if (!heroId.equals(fileHero)) throw new IOException("APHM hero id mismatch in " + resource + ": " + fileHero);

            int boneCount = in.readUnsignedShort();
            int meshCount = in.readUnsignedShort();
            if (boneCount == 0 || boneCount > MAX_BONES) throw new IOException("Invalid APHM bone count in " + resource + ": " + boneCount);
            if (meshCount == 0 || meshCount > MAX_MESHES) throw new IOException("Invalid APHM mesh count in " + resource + ": " + meshCount);

            var bones = new ArrayList<Bone>(boneCount);
            var boneIndices = new HashMap<String, Integer>(boneCount * 2);
            for (int i = 0; i < boneCount; i++) {
                String name = readString(in, resource);
                if (name.isBlank() || boneIndices.putIfAbsent(name, i) != null)
                    throw new IOException("Empty or duplicate APHM bone name at index " + i + " in " + resource);
                int parent = in.readInt();
                if (parent < -1 || parent >= boneCount || parent == i)
                    throw new IOException("Invalid APHM parent index for bone " + name + " in " + resource + ": " + parent);
                float x = finite(in.readFloat(), "bone position", resource);
                float y = finite(in.readFloat(), "bone position", resource);
                float z = finite(in.readFloat(), "bone position", resource);
                float qx = finite(in.readFloat(), "bone rotation", resource);
                float qy = finite(in.readFloat(), "bone rotation", resource);
                float qz = finite(in.readFloat(), "bone rotation", resource);
                float qw = finite(in.readFloat(), "bone rotation", resource);
                float qLength = qx * qx + qy * qy + qz * qz + qw * qw;
                if (qLength < 1.0e-8f || Math.abs(qLength - 1f) > 0.01f)
                    throw new IOException("Invalid APHM bind quaternion for bone " + name + " in " + resource);
                bones.add(new Bone(name, parent, x, y, z, qx, qy, qz, qw));
            }
            validateBoneParents(bones, resource);

            var meshes = new ArrayList<Mesh>(meshCount);
            for (int meshIndex = 0; meshIndex < meshCount; meshIndex++) {
                String name = readString(in, resource);
                String material = readString(in, resource);
                String texturePath = readString(in, resource);
                if (name.isBlank() || material.isBlank()) throw new IOException("Empty APHM mesh/material name in " + resource);
                if (!isValidTexturePath(texturePath, heroId))
                    throw new IOException("Invalid APHM texture path in " + resource + ": " + texturePath);
                Identifier texture = Identifier.fromNamespaceAndPath(Duet.MOD_ID, texturePath);
                verifyTexture(texturePath, resource);

                long vertexCountLong = Integer.toUnsignedLong(in.readInt());
                long indexCountLong = Integer.toUnsignedLong(in.readInt());
                if (vertexCountLong == 0 || vertexCountLong > MAX_VERTICES_PER_MESH)
                    throw new IOException("Invalid APHM vertex count for " + name + " in " + resource + ": " + vertexCountLong);
                if (indexCountLong == 0 || indexCountLong > MAX_INDICES_PER_MESH || indexCountLong % 3 != 0)
                    throw new IOException("Invalid APHM triangle index count for " + name + " in " + resource + ": " + indexCountLong);
                int vertexCount = (int) vertexCountLong;
                int indexCount = (int) indexCountLong;
                long required = (long) vertexCount * 80L + (long) indexCount * 4L;
                if (required > in.available()) throw new EOFException("Truncated APHM mesh " + name + " in " + resource);

                float[] vertices = new float[Math.multiplyExact(vertexCount, 24)];
                for (int vertex = 0; vertex < vertexCount; vertex++) {
                    int base = vertex * 24;
                    for (int component = 0; component < 8; component++)
                        vertices[base + component] = finite(in.readFloat(), "vertex attribute", resource);
                    float normalLength = vertices[base + 5] * vertices[base + 5]
                            + vertices[base + 6] * vertices[base + 6] + vertices[base + 7] * vertices[base + 7];
                    if (normalLength < 1.0e-8f || Math.abs(normalLength - 1f) > 0.03f)
                        throw new IOException("Invalid APHM vertex normal in mesh " + name + " in " + resource);
                    for (int influence = 0; influence < 8; influence++) {
                        int bone = in.readUnsignedShort();
                        if (bone >= boneCount) throw new IOException("Out-of-range APHM vertex bone in mesh " + name + " in " + resource);
                        vertices[base + 8 + influence] = bone;
                    }
                    float weightSum = 0f;
                    for (int influence = 0; influence < 8; influence++) {
                        float weight = finite(in.readFloat(), "skin weight", resource);
                        if (weight < 0f) throw new IOException("Negative APHM skin weight in mesh " + name + " in " + resource);
                        vertices[base + 16 + influence] = weight;
                        weightSum += weight;
                    }
                    if (Math.abs(weightSum - 1f) > 1.0e-4f)
                        throw new IOException("Unnormalized APHM skin weights in mesh " + name + " in " + resource + ": " + weightSum);
                }
                int[] indices = new int[indexCount];
                for (int i = 0; i < indexCount; i++) {
                    long index = Integer.toUnsignedLong(in.readInt());
                    if (index >= vertexCount) throw new IOException("Out-of-range APHM triangle index in mesh " + name + " in " + resource);
                    indices[i] = (int) index;
                }
                meshes.add(new Mesh(name, material, texturePath, texture, vertexCount, vertices, indices));
            }
            if (in.read() != -1) throw new IOException("Trailing bytes in APHM resource: " + resource);
            return new HeroModel(heroId, bones, boneIndices, meshes);
        } catch (ArithmeticException | NegativeArraySizeException malformed) {
            throw new IOException("Invalid APHM sizes in " + resource, malformed);
        } catch (EOFException truncated) {
            throw new IOException("Truncated APHM resource: " + resource, truncated);
        }
    }

    private static void validateBoneParents(List<Bone> bones, String resource) throws IOException {
        for (int i = 0; i < bones.size(); i++) {
            int current = i;
            for (int steps = 0; current >= 0; steps++) {
                if (steps >= bones.size()) throw new IOException("Cycle in APHM bone hierarchy at " + bones.get(i).name() + " in " + resource);
                current = bones.get(current).parentIndex();
            }
        }
    }

    private static String readString(DataInputStream in, String resource) throws IOException {
        int length = in.readUnsignedShort();
        if (length == 0) return "";
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated APHM string in " + resource);
        try {
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException malformed) {
            throw new IOException("Invalid UTF-8 string in " + resource, malformed);
        }
    }

    private static float finite(float value, String field, String resource) throws IOException {
        if (!Float.isFinite(value)) throw new IOException("Non-finite APHM " + field + " in " + resource);
        return value;
    }

    private static boolean isValidTexturePath(String path, String heroId) {
        return path.startsWith("textures/hero/" + heroId + "/") && path.endsWith(".png")
                && !path.contains("..") && path.indexOf('\\') < 0 && path.indexOf(':') < 0;
    }

    private static void verifyTexture(String texturePath, String modelResource) throws IOException {
        String textureResource = "/assets/apexduet/" + texturePath;
        try (InputStream input = HeroModelAssets.class.getResourceAsStream(textureResource)) {
            if (input == null) throw new IOException("Missing APHM texture " + textureResource + " referenced by " + modelResource);
            if (input.read() < 0) throw new IOException("Empty APHM texture " + textureResource + " referenced by " + modelResource);
        }
    }

    public record Bone(String name, int parentIndex, float x, float y, float z,
                       float qx, float qy, float qz, float qw) {}

    public static final class HeroModel {
        private final String id;
        private final List<Bone> bones;
        private final Map<String, Integer> boneIndices;
        private final List<Mesh> meshes;

        private HeroModel(String id, List<Bone> bones, Map<String, Integer> boneIndices, List<Mesh> meshes) {
            this.id = id;
            this.bones = List.copyOf(bones);
            this.boneIndices = Map.copyOf(boneIndices);
            this.meshes = List.copyOf(meshes);
        }

        public String id() { return id; }
        public List<Bone> bones() { return bones; }
        public List<Mesh> meshes() { return meshes; }
        public int boneIndex(String name) { return boneIndices.getOrDefault(name, -1); }
    }

    /** Primitive accessors keep the parsed arrays private and avoid copying multi-megabyte meshes. */
    public static final class Mesh {
        private final String name;
        private final String material;
        private final String texturePath;
        private final Identifier texture;
        private final Identifier emission;
        private final int vertexCount;
        private final float[] vertices;
        private final int[] indices;

        private Mesh(String name, String material, String texturePath, Identifier texture,
                     int vertexCount, float[] vertices, int[] indices) {
            this.name = name;
            this.material = material;
            this.texturePath = texturePath;
            this.texture = texture;
            this.emission = emissionFor(texturePath);
            this.vertexCount = vertexCount;
            this.vertices = vertices;
            this.indices = indices;
        }

        public String name() { return name; }
        private static Identifier emissionFor(String texturePath) {
            if (!texturePath.endsWith("_col.png")) return null;
            String path = texturePath.substring(0, texturePath.length() - "_col.png".length()) + "_ilm.png";
            return HeroModelAssets.class.getResource("/assets/apexduet/" + path) == null
                    ? null : Identifier.fromNamespaceAndPath(Duet.MOD_ID, path);
        }
        public String material() { return material; }
        public String texturePath() { return texturePath; }
        public Identifier texture() { return texture; }
        public Identifier emission() { return emission; }
        public int vertexCount() { return vertexCount; }
        public int indexCount() { return indices.length; }
        public float positionX(int vertex) { return vertex(vertex, 0); }
        public float positionY(int vertex) { return vertex(vertex, 1); }
        public float positionZ(int vertex) { return vertex(vertex, 2); }
        public float u(int vertex) { return vertex(vertex, 3); }
        public float v(int vertex) { return vertex(vertex, 4); }
        public float normalX(int vertex) { return vertex(vertex, 5); }
        public float normalY(int vertex) { return vertex(vertex, 6); }
        public float normalZ(int vertex) { return vertex(vertex, 7); }
        public int boneIndex(int vertex, int influence) { return (int) vertex(vertex, 8 + influence); }
        public float weight(int vertex, int influence) { return vertex(vertex, 16 + influence); }
        public int index(int index) { return indices[index]; }

        private float vertex(int vertex, int component) {
            if (vertex < 0 || vertex >= vertexCount || component < 0 || component >= 24)
                throw new IndexOutOfBoundsException("vertex=" + vertex + ", component=" + component);
            return vertices[vertex * 24 + component];
        }
    }
}
