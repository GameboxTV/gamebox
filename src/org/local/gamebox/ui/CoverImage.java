package org.local.gamebox.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.local.gamebox.Platform;
import org.local.gamebox.scrape.Library;

import java.io.File;
import java.util.HashMap;

/**
 * 封面位图：一处解码、一处缓存、一处失效。
 *
 * <p>以前这三件事写了三份（海报墙、详情页、下载页），采样率还是三个不同的数； 「清缓存」得由业务代码记得喊 GameCard.clearCache()。
 * 现在缓存按文件的修改时间自己失效：文件被换掉或被删掉，下一次取图就是新的。
 */
public class CoverImage {
    private static final HashMap<String, Bitmap> cache = new HashMap<>();
    private static final HashMap<String, Long> stamp = new HashMap<>();
    private static final int MAX = 40;

    /** 没有封面文件时返回 null。sample = 降采样倍数（越小越清晰）。 */
    public static Bitmap load(Platform platform, String romBase, int sample) {
        File f = Library.coverFile(platform, romBase);
        long at = f.exists() ? f.lastModified() : 0L;
        String key = platform.id + "/" + romBase + "@" + sample;
        if (at == 0L) {
            cache.remove(key);
            stamp.remove(key);
            return null;
        }
        Long known = stamp.get(key);
        if (known != null && known.longValue() == at) {
            Bitmap hit = cache.get(key);
            if (hit != null) return hit;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap bm = BitmapFactory.decodeFile(f.getPath(), o);
        if (bm == null) return null;
        if (cache.size() >= MAX) {
            cache.clear();
            stamp.clear();
        }
        cache.put(key, bm);
        stamp.put(key, at);
        return bm;
    }
}
