package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import net.minecraft.client.renderer.texture.*;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.zip.*;

/** Local cache of texture placements and generated levels. Check dimensions and every source pixel. */
public final class AtlasFiles {
    public interface Rotation { boolean am$rotated(); }
    private static final int MAGIC=0x41544C31;
    private static final int LIMIT = 16*1024*1024;
    private static final ThreadLocal<AtlasFiles> current=new ThreadLocal<>();
    private static final ThreadLocal<AtlasFiles> before=new ThreadLocal<>();

    /** On Forge the sprite levels are generated before the stitcher has seen all placements. */
    public static void begin() {
        current.remove();
        before.remove();
        if (!Feature.BOOT_ATLAS_CACHE.on() || !Instant.loader()) return;
        AtlasFiles early=new AtlasFiles(0,0,0,0);
        early.readEarly();
        before.set(early);
    }

    private void readEarly() {
        if (!Files.isRegularFile(archive)) return;
        try (DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(archive))))) {
            if (in.readInt()!=MAGIC) return;
            int count=in.readInt();
            if (count<0 || count>65536) return;
            for (int i=0; i<count; i++) {
                String name=in.readUTF();
                Tile t=new Tile();
                int levels=in.readInt();
                if (levels<1 || levels>13) throw new IOException();
                t.levels=new int[levels][];
                for(int j=0;j<levels;j++) {
                    int size=in.readInt();
                    if (size<1 || size>LIMIT-pixels) throw new IOException();
                    pixels+=size;
                    t.levels[j]=new int[size];
                    for(int k=0;k<size;k++) t.levels[j][k]=in.readInt();
                }
                tiles.put(name,t);
            }
            if (in.read()!=-1) throw new IOException();
        } catch (IOException | RuntimeException broken) { tiles.clear(); pixels=0; }
    }

    private void saveEarly() {
        Path temp=archive.resolveSibling(archive.getFileName()+".part");
        try {
            tiles.keySet().retainAll(byName.keySet());
            tiles.values().removeIf(t->t.levels==null);
            if (tiles.isEmpty()) return;
            Files.createDirectories(archive.getParent());
            try (DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temp))))) {
                out.writeInt(MAGIC);
                out.writeInt(tiles.size());
                for (Map.Entry<String,Tile> e:tiles.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeInt(e.getValue().levels.length);
                    for (int[] level:e.getValue().levels) {
                        out.writeInt(level.length);
                        for(int color:level) out.writeInt(color);
                    }
                }
            }
            Files.move(temp,archive,StandardCopyOption.REPLACE_EXISTING);
        } catch(IOException | RuntimeException ignored) {
            try { Files.deleteIfExists(temp); } catch (IOException failure) {}
        }
    }

    private final Path archive;
    private final Map<TextureAtlasSprite,String> keys=new IdentityHashMap<>();
    private final List<TextureAtlasSprite> sprites=new ArrayList<>();
    private final Map<String,TextureAtlasSprite> byName=new TreeMap<>();
    private final Map<String,Tile> tiles=new HashMap<>();
    private int pixels,reused;
    public int width,height;
    private final int levels,spanX,spanY,maximum;
    private boolean found;
    public static int hits;

    private static final class Tile {
        int x,y,w,h;
        boolean rotated;
        int[][] levels;
    }

    private AtlasFiles(int levels,int x,int y,int limit) {
        this.levels=levels; spanX=x; spanY=y; maximum=limit;
        archive=Instant.dir().resolve("atlas-"+x+"-"+y+"-"+levels+".bin");
    }

    public static AtlasFiles open(Set<Stitcher.Holder> input,int levels,int x,int y,int limit) {
        current.remove();
        if (!Feature.BOOT_ATLAS_CACHE.on()) return null;
        if (input.size()<64 || levels<0 || levels>12) {
            Log.info("Small or custom texture atlas: "+input.size()+" sprites and "+levels+" levels");
            return null;
        }
        AtlasFiles file=new AtlasFiles(levels,x,y,limit);
        for (Stitcher.Holder h:input) {
            TextureAtlasSprite sprite=h.getAtlasSprite();
            String key=sprite.getIconName();
            if (file.byName.containsKey(key)) {
                int duplicate=0;
                while(file.byName.containsKey(key= sprite.getIconName()+"#"+(++duplicate))) {}
            }
            file.keys.put(sprite,key);
            file.byName.put(key,sprite);
        }
        file.read();
        current.set(file);
        return file;
    }

    private void read() {
        if (!Files.isRegularFile(archive)) return;
        try (DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(archive))))) {
            if (in.readInt()!=MAGIC || in.readInt()!=maximum || in.readInt()!=byName.size()) return;
            int w=in.readInt(), h=in.readInt();
            if (w<1 || w>spanX || h<1 || h>spanY) return;
            for (int i=0;i<byName.size();i++) {
                String name=in.readUTF();
                TextureAtlasSprite icon=byName.get(name);
                if (icon==null || tiles.containsKey(name)) return;
                Tile t=new Tile();
                if ((t.w=in.readInt())!=icon.getIconWidth() || (t.h=in.readInt())!=icon.getIconHeight()) return;
                t.x=in.readInt(); t.y=in.readInt(); t.rotated=in.readBoolean();
                if (t.x<0 || t.y<0 || t.x>=w || t.y>=h) return;
                int count=in.readInt();
                if (count!=0) {
                    if (count!=levels+1) return;
                    t.levels=new int[count][];
                    for (int k=0;k<count;k++) {
                        int n=in.readInt();
                        if (n<1 || n>LIMIT-pixels || n!=(t.w>>k)*(t.h>>k)) return;
                        pixels+=n;
                        t.levels[k]=new int[n];
                        for (int p=0;p<n;p++) t.levels[k][p]=in.readInt();
                    }
                }
                sprites.add(icon);
                tiles.put(name,t);
            }
            if (in.read()!=-1) return;
            width=w; height=h; found=true;
        } catch (IOException | RuntimeException ignored) {
            // The regular stitcher handles changed, partial and old files.
        } finally {
            if (!found) { sprites.clear(); tiles.clear(); pixels=0; }
        }
    }

    public boolean matched() { return found; }
    public List<TextureAtlasSprite> positions(int w,int h,List<TextureAtlasSprite> live) {
        if (found) {
            for (TextureAtlasSprite icon:sprites) {
                Tile t=tiles.get(keys.get(icon));
                icon.initSprite(width,height,t.x,t.y,t.rotated);
            }
            return new ArrayList<>(sprites);
        }
        // Forge asks for the stitched positions twice. Both calls describe the same placement.
        if (!sprites.isEmpty()) return live;
        width=w; height=h;
        if (live.size()!=byName.size()) {
            Log.info("Custom texture layout: "+live.size()+" placed, "+byName.size()+" registered");
            current.remove(); return live;
        }
        for (TextureAtlasSprite icon:live) {
            Tile t=new Tile();
            t.w=icon.getIconWidth(); t.h=icon.getIconHeight();
            t.x=icon.getOriginX(); t.y=icon.getOriginY();
            t.rotated=((Rotation)icon).am$rotated();
            tiles.put(keys.get(icon),t);
            sprites.add(icon);
        }
        return live;
    }

    public static int[][] levels(TextureAtlasSprite icon,int level,int w,int[][] source) {
        AtlasFiles file=current.get();
        Tile t=null;
        if (file!=null && level==file.levels) t=file.tiles.get(file.keys.get(icon));
        if (file==null && before.get()!=null && level>0 && level<=12) {
            file=before.get();
            String id=level+":"+w+":"+icon.getIconName();
            file.byName.put(id,icon);
            t=file.tiles.computeIfAbsent(id,k->new Tile());
        }
        if (t==null || icon.hasAnimationMetadata() || source.length==0 || source[0]==null)
            return TextureUtil.generateMipmapData(level,w,source);
        for (int i=1;i<source.length;i++) if (source[i]!=null) return TextureUtil.generateMipmapData(level,w,source);
        if (t.levels!=null && t.levels.length==level+1 && Arrays.equals(t.levels[0],source[0])) {
            file.reused++;
            int[][] copy=t.levels.clone();
            copy[0]=source[0];
            for(int i=1;i<copy.length;i++) copy[i]=copy[i].clone();
            return copy;
        }
        int[][] result=TextureUtil.generateMipmapData(level,w,source);
        if (file.pixels+source[0].length*2<LIMIT) {
            t.levels=result.clone();
            for(int i=0;i<result.length;i++) {
                if (result[i]==null) { t.levels=null; break; }
                t.levels[i]=result[i].clone();
                file.pixels+=result[i].length;
            }
        } else t.levels=null;
        return result;
    }

    public static void finish() {
        AtlasFiles file=current.get();
        current.remove();
        AtlasFiles early=before.get();
        before.remove();
        if (early!=null) early.saveEarly();
        if (file==null) return;
        if (early!=null) file.reused+=early.reused;
        if (file.sprites.size()!=file.byName.size()) {
            Log.info("Deferred texture layout: "+file.sprites.size()+" placed, "+file.byName.size()+" registered");
            return;
        }
        hits=file.reused;
        Log.info("Texture atlas: "+file.sprites.size()+" sprites, "+file.reused+" unchanged, reused layout="+file.found);
        file.save();
    }

    private void save() {
        Path temp=archive.resolveSibling(archive.getFileName()+".part");
        try {
            Files.createDirectories(archive.getParent());
            try (DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temp))))) {
                out.writeInt(MAGIC);out.writeInt(maximum);out.writeInt(sprites.size());
                out.writeInt(width);out.writeInt(height);
                for (TextureAtlasSprite icon:sprites) {
                    Tile t=tiles.get(keys.get(icon));
                    out.writeUTF(keys.get(icon));out.writeInt(t.w);out.writeInt(t.h);
                    out.writeInt(t.x);out.writeInt(t.y);out.writeBoolean(t.rotated);
                    out.writeInt(t.levels==null?0:t.levels.length);
                    if (t.levels!=null) for (int[] image:t.levels) {
                        out.writeInt(image.length);
                        for (int pixel:image) out.writeInt(pixel);
                    }
                }
            }
            Files.move(temp,archive,StandardCopyOption.REPLACE_EXISTING);
        } catch(IOException | RuntimeException failed) {
            try { Files.deleteIfExists(temp); } catch(IOException ignored) {}
        }
    }
}
