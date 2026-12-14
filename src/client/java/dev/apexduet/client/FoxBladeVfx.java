package dev.apexduet.client;

import org.joml.Vector3f;
import static dev.apexduet.client.FoxBladeMotion.Clip;

final class FoxBladeVfx {
    interface Sink {void vertex(float x,float y,float z,float u,float v,int rgb,float alpha);}
    interface Wrist {Motion.Pose at(float t);}

    // Stations on the luminous bevel in fox_blades_{right,left}.bin, relative to the grip.
    private static final float[] X={.185f,.216f,.241f,.320f,.415f,.500f,.566f,.615f,.652f,.675f,.695f,.713f,.728f,.745f};
    private static final float[] EDGE={-.031f,-.0305f,-.030f,-.0295f,-.0278f,-.0237f,-.0181f,-.012f,-.0046f,.0023f,.0112f,.0222f,.0358f,.054f};
    private static final float[] SPINE={.020f,.0252f,.028f,.0292f,.0311f,.0358f,.0396f,.0438f,.047f,.0488f,.0502f,.0515f,.0528f,.054f};
    private static final int WHITE=0xffffff;
    private static float cap(float a){return Math.clamp(a,0f,1f);}
    private static float smooth(float a){a=cap(a);return a*a*(3-2*a);}
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float sin(float a){return (float)Math.sin(a);}
    private static float cos(float a){return (float)Math.cos(a);}
    private static float gate(float t,float a,float b,float rise,float fall){
        return smooth((t-a)/rise)*smooth((b-t)/fall);
    }
    private static float row(float x,float[] y){
        for(int j=1;j<X.length;j++)if(x<=X[j])return mix(y[j-1],y[j],cap((x-X[j-1])/(X[j]-X[j-1])));
        return y[X.length-1];
    }
    private static void put(Sink s,float x,float y,float z,float u,float v,int start,int end,int rgb,float alpha){
        s.vertex(x,y,z,(.5f+255*cap(u))/256,(start+.5f+(end-start)*cap(v))/512,rgb,cap(alpha));
    }
    private static void put(Sink s,Vector3f p,float u,float v,int start,int end,float alpha){
        put(s,p.x,p.y,p.z,u,v,start,end,WHITE,alpha);
    }
    static Vector3f position(Motion.Pose p,float x,float y,float z){
        return new Vector3f(x,y,z).mul(FoxBladeMotion.SCALE).rotate(p.rotation()).add(p.x(),p.y(),p.z());
    }
    static float edgeY(float along){return row(.205f+.54f*cap(along),SPINE);}

    static float ink(float u,float t){
        return smooth((t-1.00f-.28f*u)/.14f)*(1-smooth((t-1.89f-.45f*(1-u))/.12f));
    }
    private static void coating(Sink s,int idx,boolean outer,int face,float t){
        float x=X[idx],u=(x-X[0])/.56f,d=ink(u,t);
        if(face==0){
            int j=Math.max(0,idx-1),k=Math.min(X.length-1,idx+1);
            float dx=X[k]-X[j],dy=EDGE[k]-EDGE[j],h=(float)Math.hypot(dx,dy);
            float w=(outer?.018f:-.011f)*(.8f+.2f*u)*(1-.71f*smooth((u-.94f)/.06f));
            put(s,x+dy*w/h,EDGE[idx]-dx*w/h,0,u,outer?1:0,0,47,WHITE,(1-d)*.79f);
        }else{
            float z=face*(.0107f-.0104f*smooth((u-.80f)/.20f));
            put(s,x,outer?SPINE[idx]+.0007f:EDGE[idx]-.001f,z,u,outer?1:0,208,231,WHITE,d);
        }
    }
    private static void coat(Sink s,int face,float t){
        for(int j=0;j<X.length-1;j++){
            coating(s,j,false,face,t);coating(s,j,true,face,t);
            coating(s,j+1,true,face,t);coating(s,j+1,false,face,t);
        }
    }
    static void aura(Sink s,Clip c,boolean r,float t){
        aura(s,c,r,t,false);
    }
    static float coatingTime(Clip c,float t,boolean litDraw){
        boolean first=c==Clip.DRAW&&!litDraw;
        return c==Clip.INSPECT?t:first?1.76f+Math.max(0,t-.67f)*1.85f:-20;
    }
    static void aura(Sink s,Clip c,boolean r,float t,boolean litDraw){
        float it=coatingTime(c,t,litDraw);
        coat(s,0,it);
        if(it>1.0f && it<2.47f){
            ignite(s,it,1.85f,.49f);
        }
        if(c.equip()&&litDraw)ignite(s,t,.78f,.24f);
        // Red-black coils around each returning blade are visible in BV13FiUB5Ecc at 60.0, 62.0 and 65.0.
        float age=switch(c){
            case SLASH_RIGHT -> r?t-.63f:-10;
            case SLASH_LEFT -> t-.70f;
            case COMBO_FINISH -> r?t-.96f:-10;
            case HEAVY -> !r?t-.31f:-10;
            default -> -10;
        };
        if(age>0 && age<.52f)coils(s,r,age);
    }
    private static void ignite(Sink s,float t,float start,float travel){
        float age=(t-start)/travel,bright=gate(age,0,1.36f,.12f,.28f);
        if(bright<.001f)return;
        float front=mix(.744f,.185f,cap(age));
        for(int side=-1;side<=1;side+=2){
            for(int j=0;j<5;j++){
                for(int k=0;k<4;k++){
                    float h=(j+(k>=2?1:0))/5f;
                    float peak=front+.028f*h-.013f*sin(h*3.141593f);
                    float left=k==1||k==2?1:-1;
                    float x=Math.clamp(peak+left*.032f,.185f,.745f);
                    put(s,x,mix(row(x,EDGE),row(x,SPINE),h),side*.012f,h,left>0?1:0,0,47,WHITE,bright);
                }
            }
        }
    }
    private static void coilPoint(Sink s,boolean r,float age,int i,float u,boolean flank,float alpha){
        float fade=1-smooth(u),phase=(r?1:-1)*(u*10.4f+age*4.1f+i*2.51f);
        float rad=(.013f+.119f*fade)*(.68f+.32f*sin(u*5f+i))*(.55f+.45f*alpha);
        float x=.053f+.67f*u+(flank?.021f:-.019f)*(.24f+.76f*fade);
        put(s,x,.010f+cos(phase)*rad,sin(phase)*rad,u,flank?1:0,232,255,WHITE,alpha);
    }
    private static void coils(Sink s,boolean r,float t){
        for(int k=0;k<2;k++)for(int j=0;j<18;j++){
            float a=j/18f,b=(j+1)/18f;
            float aa=gate(t,.008f*k+.055f*a,.48f+.025f*k-.055f*a,.09f,.16f);
            float ab=gate(t,.008f*k+.055f*b,.48f+.025f*k-.055f*b,.09f,.16f);
            if(Math.max(aa,ab)<.002f)continue;
            coilPoint(s,r,t,k,a,false,aa);coilPoint(s,r,t,k,a,true,aa);
            coilPoint(s,r,t,k,b,true,ab);coilPoint(s,r,t,k,b,false,ab);
        }
    }

    static void trail(Sink s,Clip c,boolean r,float t,Wrist history){
        trail(s,c,r,t,history,false);
    }
    static void trail(Sink s,Clip c,boolean r,float t,Wrist history,boolean litDraw){
        switch(c){
            case DRAW,REDRAW -> {if(litDraw){if(r)arc(s,history,t,.060f,.300f,.20f);else redrawFan(s,t);}}
            case INSPECT -> {
                openingArc(s,history,r,t);
                arc(s,history,t,r?3.486f:3.334f,r?3.70f:3.57f,.20f);
                inspectAir(s,history,r,t);
            }
            case SLASH_RIGHT -> {if(r)cut(s,history,t,.65f,0);}
            case SLASH_LEFT -> {if(!r)cut(s,history,t,.70f,1);}
            case COMBO_FINISH -> {if(r)pointFlash(s,history,t,.174f,.254f,.60f);}
            case HEAVY -> {
                if(!r)pointFlash(s,history,t,.173f,.261f,.64f);
                arc(s,history,t,r?1.075f:1.253f,r?1.278f:1.415f,.19f);
            }
            default -> {}
        }
    }
    // A strip between the cutting edges at actual past poses. Stop adding samples on the last
    // cut frame, then progressively erode them; the blade can already be headed back.
    private static void arc(Sink s,Wrist h,float t,float start,float stop,float tail){
        float newest=Math.min(stop,t),oldest=Math.max(start,t-tail);
        if(newest<=oldest)return;
        Vector3f a=null,b=null;
        float prior=0;
        for(int j=0;j<=14;j++){
            float at=mix(newest,oldest,j/14f),age=(t-at)/tail;
            Motion.Pose p=h.at(at);
            float inner=mix(.284f,.721f,smooth(age));
            Vector3f tip=position(p,.744f,.054f,0),root=position(p,inner,row(inner,EDGE),0);
            if(j!=0){
                put(s,a,prior,0,48,127,1-prior);put(s,b,prior,1,48,127,1-prior);
                put(s,root,age,1,48,127,1-age);put(s,tip,age,0,48,127,1-age);
            }
            a=tip;b=root;prior=age;
        }
    }

    // Registration uses the same 320x180, 70-degree hand camera as the motion tracks.
    // The luminous extension is deliberately much longer than the steel in the upgraded footage.
    private static final float PIX=(float)Math.tan(Math.toRadians(35))/90f;
    private static Vector3f screen(float x,float y,float depth){
        return new Vector3f((x-160)*PIX*depth,(90-y)*PIX*depth,-depth);
    }
    private static float sx(Vector3f v){return 160+v.x/(Math.max(.08f,-v.z)*PIX);}
    private static float sy(Vector3f v){return 90-v.y/(Math.max(.08f,-v.z)*PIX);}
    // The left-hand reveal crosses the whole screen between two recorded frames.
    // The bright rim shows the rounded trajectory above the palm during that interval.
    private static void redrawFan(Sink s,float t){
        float from=Math.max(.310f,t-.20f),to=Math.min(.535f,t);
        if(from>=to)return;
        Vector3f outer=null,inner=null;
        float last=0;
        for(int j=0;j<=36;j++){
            float at=mix(to,from,j/36f),angle=-.74f+(at-.31f)*25.2f,age=cap((t-at)/.20f);
            float x=54+166*sin(angle),y=174-69*cos(angle);
            float w=.26f*(1-smooth(age));
            var rim=screen(x,y,1.04f);
            var body=screen(mix(x,79,w),mix(y,145,w),1.045f);
            if(j>0){
                put(s,outer,last,0,48,127,1-last);put(s,inner,last,1,48,127,1-last);
                put(s,body,age,1,48,127,1-age);put(s,rim,age,0,48,127,1-age);
            }
            outer=rim;inner=body;last=age;
        }
    }
    // The opening spin is filmed at 30 Hz. The edge leaps by as much as 160 px between
    // two exposures: sampling a straight chord between those tips loses both arches.
    // These are the leading rim positions on frames 5..12 of the 44.267 s inspection.
    private static final float[] OPEN_R={374,342,258,165,124,56,-7,-31};
    private static final float[] OPEN_L={-56,-21,114,189,235,279,317,345};
    private static float openingX(float frame,boolean r){
        float[] rail=r?OPEN_R:OPEN_L;
        float f=Math.clamp(frame-5,0,7);
        int i=Math.min((int)f,6);
        float u=f-i;
        float p=rail[i],q=rail[i+1];
        float dp=.5f*(q-rail[Math.max(0,i-1)]),dq=.5f*(rail[Math.min(7,i+2)]-p);
        return (1-u)*(1-u)*((1+2*u)*p+u*dp)+u*u*((3-2*u)*q+(u-1)*dq);
    }
    private static void openingArc(Sink s,Wrist history,boolean r,float t){
        if(t<5/30f||t>.665f)return;
        float f=t*30f,hold=Math.min(f,12);
        float fresh=openingX(hold,r),tail=openingX(Math.max(5,f-8.2f),r);
        float a=gate(t,5/30f,.665f,.026f,.135f);
        float z=Math.clamp(-history.at(hold/30f).z()*.95f,.54f,.89f);
        float fade=smooth((f-12)/7.5f);
        Vector3f top0=null,bot0=null;
        for(int i=0;i<=32;i++){
            float u=i/32f,x=mix(fresh,tail,u);
            float offset=x-(r?177f:87f);
            float ridge=(r?69:82)+(r?.00231f:.00164f)*offset*offset;
            float width=(r?39:31)*(.018f+.982f*(1-smooth(u)))*(1-.91f*fade);
            width*=.012f+.988f*smooth(u/.14f);
            // The curve stays in place as it fades while the steel rotates into the flat hold.
            Vector3f top=screen(x,ridge-.115f*width,z),bot=screen(x,ridge+.885f*width,z);
            if(i!=0){
                float old=(i-1f)/32f;
                float priorAlpha=a*(1-.86f*smooth(old)),alpha=a*(1-.86f*smooth(u));
                put(s,top0,old,0,48,127,priorAlpha);put(s,bot0,old,1,48,127,priorAlpha);
                put(s,bot,u,1,48,127,alpha);put(s,top,u,0,48,127,alpha);
            }
            top0=top;bot0=bot;
        }
    }
    private static void cut(Sink s,Wrist h,float t,float gone,int kind){
        boolean diagonal=kind==0;
        float start=diagonal?.163f:.205f,end=diagonal?.252f:.296f;
        if(t<=start||t>=gone)return;
        float travel=smooth((t-start)/(end-start)),decay=smooth((t-(diagonal?.43f:.49f))/(gone-(diagonal?.43f:.49f)));
        var p=h.at(Math.min(t,end));
        var edge=position(p,.745f,.054f,0);
        float attach=1-smooth((t-start)/(end-start));
        float tipX=sx(edge),tipY=sy(edge);
        float front=diagonal?mix(224,-31,travel):mix(95,353,travel);
        float back=diagonal?mix(416,26,decay):mix(-64,300,decay);
        float depth=Math.clamp(-edge.z*.62f,.24f,.73f);
        int band=256+kind*80,n=28;
        var a=new Vector3f();var b=new Vector3f();
        float alpha=gate(t,start,gone,.015f,.105f);
        for(int j=0;j<=n;j++){
            float u=j/(float)n,x=mix(front,back,u);
            float y=diagonal?173f-.496f*x:89f+12f*(x-155)*(x-155)/(165f*165f);
            float atEdge=diagonal?173f-.496f*tipX:89f+12f*(tipX-155)*(tipX-155)/(165f*165f);
            y+=Math.clamp(tipY-atEdge,-15f,15f)*attach*(1-u);
            float shape=.03f+.97f*(float)Math.pow(1-u,.80);
            float width=(diagonal?61f:52f)*shape*(1-.33f*decay);
            // The freshly emitted leading end folds back onto the physical blade in the first two frames.
            float opening=diagonal?1-attach*.79f*smooth(u/.68f):1;
            width*=opening;
            float lead=1-smooth(u/.095f);
            width*=1-lead*.98f;
            y+=lead*attach*(diagonal?11f:25f);
            float yTop=y-width*.18f;
            Vector3f top=screen(x,yTop,depth),bot=screen(x,yTop+width,depth);
            if(j>0){
                put(s,a,(j-1f)/n,0,band,band+79,alpha);put(s,b,(j-1f)/n,1,band,band+79,alpha);
                put(s,bot,u,1,band,band+79,alpha);put(s,top,u,0,band,band+79,alpha);
            }
            a.set(top);b.set(bot);
        }
    }
    private static void pointFlash(Sink s,Wrist h,float t,float start,float contact,float gone){
        if(t<=start||t>=gone)return;
        boolean heavy=gone>.62f;
        var tip=position(h.at(Math.min(t,contact)),.745f,.054f,0);
        float late=smooth((t-contact)/(gone-contact));
        // The bright tip reaches the crosshair first; its afterimage contracts from the wrist.
        float arrive=smooth((t-start)/(.241f-start));
        float tx=mix(heavy?80:98,Math.clamp(sx(tip),158,166),arrive);
        float ty=mix(heavy?155:129,Math.clamp(sy(tip),84,94),arrive);
        float extent=mix(222,heavy?96:34,smooth((t-.285f)/(heavy?.235f:.185f)));
        float a=gate(t,start,gone,.012f,.145f),z=Math.clamp(-tip.z*.32f,.17f,.29f);
        float flare=gate(t,start,contact+.075f,.014f,.09f);
        float white=gate(t,start,heavy?.279f:.248f,.012f,heavy?.045f:.037f);
        float cooling=smooth((t-contact-.010f)/(heavy?.28f:.22f));
        Vector3f prevT=null,prevB=null;
        for(int j=0;j<=20;j++){
            float u=j/20f,x=tx-extent*u;
            float y=ty+extent*(heavy?.315f:.127f)*u-2*sin(3.14159f*u);
            float width=(heavy?127:72)*(.023f+.977f*(float)Math.pow(u,.64))*(1-.55f*late);
            Vector3f top=screen(x,y-.18f*width,z),bot=screen(x,y+.82f*width,z);
            if(j>0){
                int shade=0xff0000 | Math.round(255-189*cooling)<<8 | Math.round(255-199*cooling);
                put(s,prevT.x,prevT.y,prevT.z,(j-1)/20f,0,416,495,shade,a);
                put(s,prevB.x,prevB.y,prevB.z,(j-1)/20f,1,416,495,shade,a);
                put(s,bot.x,bot.y,bot.z,u,1,416,495,shade,a);put(s,top.x,top.y,top.z,u,0,416,495,shade,a);
                if(white>.002f){
                    float strength=white*(heavy?.97f:.90f), left=(j-1)/20f;
                    Vector3f hi0=new Vector3f(prevT).lerp(prevB,.14f),hi1=new Vector3f(top).lerp(bot,.14f);
                    Vector3f lo0=new Vector3f(prevT).lerp(prevB,.76f),lo1=new Vector3f(top).lerp(bot,.76f);
                    put(s,hi0,.50f,.49f,496,511,strength);put(s,lo0,.51f,.48f,496,511,strength*(1-.85f*left));
                    put(s,lo1,.51f,.48f,496,511,strength*(1-.85f*u));put(s,hi1,.50f,.49f,496,511,strength);
                }
            }
            prevT=top;prevB=bot;
        }
        if(flare>.002f){
            float rad=(heavy?24f:14f)*PIX*z;
            var anchor=screen(tx,ty,z-.001f);
            anchor.y-=rad;
            billboard(s,anchor,rad,rad*2,0,496,511,WHITE,flare*.85f);
        }
    }
    private static void billboard(Sink s,Vector3f p,float w,float h,float lean,int band,int end,int rgb,float a){
        put(s,p.x-w,p.y,p.z,0,1,band,end,rgb,a);put(s,p.x+w,p.y,p.z,1,1,band,end,rgb,a);
        put(s,p.x+w+lean,p.y+h,p.z,1,0,band,end,rgb,a);put(s,p.x-w+lean,p.y+h,p.z,0,0,band,end,rgb,a);
    }
    private static void inspectAir(Sink s,Wrist history,boolean right,float t){
        if(t<.96f||t>3.23f)return;
        // Emission follows both blades; after emission the soot rises toward the screen top
        // even though the lower blade is turned the opposite way.
        for(int k=0;k<9;k++){
            float u=(k+.35f)/9,x=.185f+.56f*u,seed=k*2.31f+(right?.3f:1.62f);
            float density=gate(t,.965f+.23f*u,3.15f-.18f*u,.24f,.55f);
            if(density<.002f)continue;
            Motion.Pose p=history.at(Math.max(0,t-.08f-.035f*(1+sin(seed+t*4))));
            var base=position(p,x,mix(row(x,EDGE),row(x,SPINE),.48f),0);
            base.z+=.012f;
            float kScale=FoxBladeMotion.SCALE;
            float h=kScale*(.08f+.069f*(1+sin(seed+t*3.1f)))*density;
            float w=kScale*(.060f+.018f*(1+cos(seed+t*2.2f)));
            billboard(s,base,w,h,(right?1:-1)*kScale*(.040f+.025f*sin(seed+t*3.7f)),128,207,WHITE,density*.91f);
        }
        for(int k=0;k<25;k++){
            float u=(k+.37f)/25,born=1.91f+.46f*u+.023f*sin(6.9f*k);
            float life=.27f+.16f*(.5f+.5f*sin(k*2.73f)),age=(t-born)/life;
            if(age<=0||age>=1)continue;
            float x=.745f-.56f*u;
            var p=position(history.at(born),x,row(x,SPINE),0);
            p.add(.11f*age*sin(k*4.1f),.11f*age+.15f*age*(.5f+.5f*sin(k))-.035f*age*age,.025f*age);
            float a=gate(age,0,1,.09f,.58f);
            billboard(s,p,.0025f,.0075f,.006f*sin(k),496,511,0xffa48a,a);
        }
    }
    private FoxBladeVfx(){}
}
