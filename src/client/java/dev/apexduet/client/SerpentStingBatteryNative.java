package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/** Original weighted CellSplit prop, driven by its original per-joint inspect transforms. */
final class SerpentStingBatteryNative {
    private static final String[] JOINTS = {
            "def_c_base", "def_c_top01", "def_c_bottom01", "def_l_gap01"};
    private static final Part BODY = Part.load("serpent_prop_battery_body.bin");
    private static final Part LID = Part.load("serpent_prop_battery_lid.bin");
    private static final Part CORE = Part.load("serpent_prop_battery_core.bin");
    private static final Track MOTION = Track.load();
    // The exact CellSplit MATL texture is unavailable; this is the official game shield-battery color atlas fallback.
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("apexduet","textures/item/serpent_battery_native.png");
    private static final ArrayDeque<Frame> FREE = new ArrayDeque<>();

    static float duration() { return (MOTION.frames.length - 1) / MOTION.fps; }

    /** The source prop animation is already converted to the weapon's saved view-space basis. */
    static void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, float time) {
        float[][] joints = MOTION.at(time);
        Frame frame;
        synchronized (FREE) { frame = FREE.pollFirst(); }
        if (frame == null) frame = new Frame();
        frame.snapshot(joints, light, overlay);
        Frame captured = frame;
        collector.submitCustomGeometry(poses, RenderTypes.entityCutout(TEXTURE),
                (pose, out) -> { try { captured.emit(BODY, 0, pose, out); } finally { captured.finish(); } });
        collector.submitCustomGeometry(poses, RenderTypes.entityCutout(TEXTURE),
                (pose, out) -> { try { captured.emit(LID, 1, pose, out); } finally { captured.finish(); } });
        collector.order(1).submitCustomGeometry(poses, RenderTypes.entityCutout(TEXTURE),
                (pose, out) -> { try { captured.emit(CORE, 2, pose, out); } finally { captured.finish(); } });
    }

    private static final class Frame {
        private final float[] affine = new float[JOINTS.length * 12];
        private final float[] normals = new float[JOINTS.length * 9];
        private final float[][] skinned = {
                new float[BODY.rest.length / 8 * 6],
                new float[LID.rest.length / 8 * 6],
                new float[CORE.rest.length / 8 * 6]};
        private int pending;
        private int light, overlay;

        void snapshot(float[][] joints, int light, int overlay) {
            pending = 3;
            this.light = light;
            this.overlay = overlay;
            for (int joint = 0; joint < JOINTS.length; joint++) {
                float[] m = joints[joint];
                int k = joint * 12, n = joint * 9;
                float a=m[0], b=m[1], c=m[2], d=m[4], e=m[5], f=m[6], g=m[8], h=m[9], i=m[10];
                affine[k]=a; affine[k+1]=b; affine[k+2]=c; affine[k+3]=m[3];
                affine[k+4]=d; affine[k+5]=e; affine[k+6]=f; affine[k+7]=m[7];
                affine[k+8]=g; affine[k+9]=h; affine[k+10]=i; affine[k+11]=m[11];
                float det=a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g);
                if (Math.abs(det) > 1e-10f) {
                    float inv=1/det;
                    normals[n]=(e*i-f*h)*inv; normals[n+1]=(f*g-d*i)*inv; normals[n+2]=(d*h-e*g)*inv;
                    normals[n+3]=(c*h-b*i)*inv; normals[n+4]=(a*i-c*g)*inv; normals[n+5]=(b*g-a*h)*inv;
                    normals[n+6]=(b*f-c*e)*inv; normals[n+7]=(c*d-a*f)*inv; normals[n+8]=(a*e-b*d)*inv;
                } else {
                    normals[n]=a; normals[n+1]=b; normals[n+2]=c;
                    normals[n+3]=d; normals[n+4]=e; normals[n+5]=f;
                    normals[n+6]=g; normals[n+7]=h; normals[n+8]=i;
                }
            }
            skin(BODY, skinned[0]); skin(LID, skinned[1]); skin(CORE, skinned[2]);
        }

        private void skin(Part part, float[] output) {
            for (int vertex = 0; vertex < part.rest.length / 8; vertex++) {
                int r=vertex*8, w=vertex*4, dst=vertex*6;
                float x=part.rest[r], y=part.rest[r+1], z=part.rest[r+2];
                float nx=part.rest[r+5], ny=part.rest[r+6], nz=part.rest[r+7];
                float px=0, py=0, pz=0, ox=0, oy=0, oz=0;
                for (int slot = 0; slot < 4; slot++) {
                    float weight=part.weights[w+slot];
                    if (weight == 0) continue;
                    int joint=(part.bones[w+slot]&255), k=joint*12, n=joint*9;
                    px += weight*(affine[k]*x+affine[k+1]*y+affine[k+2]*z+affine[k+3]);
                    py += weight*(affine[k+4]*x+affine[k+5]*y+affine[k+6]*z+affine[k+7]);
                    pz += weight*(affine[k+8]*x+affine[k+9]*y+affine[k+10]*z+affine[k+11]);
                    ox += weight*(normals[n]*nx+normals[n+1]*ny+normals[n+2]*nz);
                    oy += weight*(normals[n+3]*nx+normals[n+4]*ny+normals[n+5]*nz);
                    oz += weight*(normals[n+6]*nx+normals[n+7]*ny+normals[n+8]*nz);
                }
                float length=(float)Math.sqrt(ox*ox+oy*oy+oz*oz);
                if (length > 1e-10f) { ox/=length; oy/=length; oz/=length; }
                else { ox=nx; oy=ny; oz=nz; }
                output[dst]=px; output[dst+1]=py; output[dst+2]=pz;
                output[dst+3]=ox; output[dst+4]=oy; output[dst+5]=oz;
            }
        }

        void emit(Part part, int partIndex, PoseStack.Pose pose, VertexConsumer out) {
            int vertexLight=partIndex==2?0xf000f0:light;
            boolean reflected=pose.pose().determinant3x3()<0;
            float[] vertices=skinned[partIndex];
            for (int n=0; n<part.indices.length; n++) {
                int index=reflected?(n&~3)+(3-(n&3)):n;
                int vertex=part.indices[index], s=vertex*6, r=vertex*8;
                out.addVertex(pose,vertices[s],vertices[s+1],vertices[s+2])
                        .setColor(255,255,255,255).setUv(part.rest[r+3],part.rest[r+4])
                        .setOverlay(overlay).setLight(vertexLight)
                        .setNormal(pose,vertices[s+3],vertices[s+4],vertices[s+5]);
            }
        }

        synchronized void finish() {
            if (--pending == 0) synchronized (FREE) { if (FREE.size() < 2) FREE.addFirst(this); }
        }
    }

    private record Part(float[] rest, byte[] bones, float[] weights, char[] indices) {
        static Part load(String name) {
            String path="/assets/apexduet/geometry/"+name;
            try (var in=open(path)) {
                if(in.readInt()!=0x53505250||in.readInt()!=1||in.readInt()!=JOINTS.length)
                    throw new IOException("CellSplit geometry header");
                int vertices=in.readInt(),count=in.readInt();
                if(vertices<=0||vertices>65535||count<=0||count>1_000_000||(count&3)!=0)
                    throw new IOException("CellSplit geometry dimensions");
                for(String joint:JOINTS)if(!joint.equals(in.readUTF()))throw new IOException("CellSplit joint order");
                float[] rest=new float[vertices*8],weights=new float[vertices*4];
                byte[] bones=new byte[vertices*4];
                for(int vertex=0;vertex<vertices;vertex++) {
                    int r=vertex*8,w=vertex*4;
                    for(int channel=0;channel<8;channel++) {
                        float value=in.readFloat();
                        if(!Float.isFinite(value))throw new IOException("CellSplit nonfinite vertex");
                        rest[r+channel]=value;
                    }
                    float nx=rest[r+5],ny=rest[r+6],nz=rest[r+7];
                    if(Math.abs(nx*nx+ny*ny+nz*nz-1)>1e-4f)throw new IOException("CellSplit normal");
                    for(int slot=0;slot<4;slot++) {
                        int bone=in.readUnsignedByte();
                        if(bone>JOINTS.length)throw new IOException("CellSplit joint index");
                        bones[w+slot]=(byte)bone;
                    }
                    float sum=0;
                    for(int slot=0;slot<4;slot++) {
                        float weight=in.readFloat();
                        if(!Float.isFinite(weight)||weight<0||weight>1)throw new IOException("CellSplit influence");
                        // SPRP retains the source skeleton's unweighted origin at index zero.
                        int sourceBone=bones[w+slot]&255;
                        if(weight>0&&sourceBone==0)throw new IOException("CellSplit weighted origin");
                        bones[w+slot]=(byte)Math.max(0,sourceBone-1);
                        weights[w+slot]=weight;sum+=weight;
                    }
                    if(Math.abs(sum-1)>1e-5f)throw new IOException("CellSplit weight sum");
                }
                char[] indices=new char[count];
                for(int i=0;i<count;i++) {
                    int index=in.readUnsignedShort();
                    if(index>=vertices)throw new IOException("CellSplit index");
                    indices[i]=(char)index;
                    if((i&3)==3&&indices[i]!=indices[i-1])throw new IOException("CellSplit triangle closure");
                }
                if(in.read()!=-1)throw new IOException("CellSplit trailing geometry data");
                return new Part(rest,bones,weights,indices);
            } catch(IOException error) { throw new UncheckedIOException("Cannot read original CellSplit geometry "+path,error); }
        }
    }

    private record Track(float fps, float[][][] frames) {
        static Track load() {
            String path="/assets/apexduet/animations/serpent_prop_battery_view.bin";
            try(var in=open(path)) {
                if(in.readInt()!=0x53504D54||in.readInt()!=1)throw new IOException("CellSplit motion header");
                float fps=in.readFloat();int count=in.readInt(),bones=in.readInt();
                if(!Float.isFinite(fps)||fps<=0||fps>240||count<2||count>12000||bones!=JOINTS.length)
                    throw new IOException("CellSplit motion dimensions");
                float[][][] frames=new float[count][bones][12];
                for(float[][] frame:frames)for(float[] matrix:frame)for(int i=0;i<12;i++) {
                    matrix[i]=in.readFloat();if(!Float.isFinite(matrix[i]))throw new IOException("CellSplit nonfinite transform");
                }
                if(in.read()!=-1)throw new IOException("CellSplit trailing motion data");
                return new Track(fps,frames);
            } catch(IOException error) { throw new UncheckedIOException("Cannot read original CellSplit motion",error); }
        }
        float[][] at(float time) {
            float frame=Math.clamp((Float.isFinite(time)?Math.max(0,time):0)*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            float[][] result=new float[JOINTS.length][12];
            for(int joint=0;joint<JOINTS.length;joint++)for(int i=0;i<12;i++)
                result[joint][i]=frames[lo][joint][i]+(frames[hi][joint][i]-frames[lo][joint][i])*u;
            return result;
        }
    }

    private static DataInputStream open(String path) throws IOException {
        return new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SerpentStingBatteryNative.class.getResourceAsStream(path),"Missing "+path)));
    }

    private SerpentStingBatteryNative() {}
}
