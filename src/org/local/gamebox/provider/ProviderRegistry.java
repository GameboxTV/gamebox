package org.local.gamebox.provider;

import java.util.ArrayList;
import java.util.List;

/**
 * 内容源接线处：加一个来源只改这个类。
 *
 * 这里不再有 attach(Context) —— context 由 App 放在那里，谁需要谁取。
 * 也不再按「一个供应商一个对象」去硬塞两条不相干的能力：
 * ROM 来源和封面来源是两条 seam。
 */
public class ProviderRegistry {
    private static final List<RomSource> ROMS = new ArrayList<>();
    private static final List<CoverSource> COVERS = new ArrayList<>();
    private static final RomSource ROM;
    private static final CoverSource COVER;

    static {
        ArchiveOrgProvider archive = new ArchiveOrgProvider();
        LibretroThumbnailsProvider libretro = new LibretroThumbnailsProvider();
        ROMS.add(archive);
        COVERS.add(libretro);
        ROM = archive;
        COVER = libretro;
    }

    public static List<RomSource> romSources() { return ROMS; }
    public static List<CoverSource> coverSources() { return COVERS; }

    public static RomSource rom() { return ROM; }
    public static CoverSource cover() { return COVER; }
}
