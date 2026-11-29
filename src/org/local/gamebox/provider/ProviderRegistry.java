package org.local.gamebox.provider;

import java.util.ArrayList;
import java.util.List;

/**
 * Single registry for all content sources. Adding/replacing a source
 * (e.g. switching ROM backend) means touching only this class.
 */
public class ProviderRegistry {
    private static final List<ContentProvider> ALL = new ArrayList<>();
    private static ContentProvider rom, cover;

    static {
        ArchiveOrgProvider a = new ArchiveOrgProvider();
        LibretroThumbnailsProvider l = new LibretroThumbnailsProvider();
        ALL.add(a);
        ALL.add(l);
        rom = a;
        cover = l;
    }

    /** Give every source the app context (bundled-asset catalogs need it). */
    public static void attach(android.content.Context ctx) {
        for (ContentProvider p : ALL) p.attach(ctx);
    }

    public static List<ContentProvider> all() { return ALL; }
    public static ContentProvider rom() { return rom; }
    public static ContentProvider cover() { return cover; }

    public static void setRom(ContentProvider p) { rom = p; }
    public static void setCover(ContentProvider p) { cover = p; }
}
