package org.local.gamebox;

/**
 * 一个平台。
 *
 * <p>这个类是「平台」这件事的唯一真相来源：有哪些平台、叫什么名字、算不算街机、 ROM 认哪些后缀、BIOS 要哪几个、内核加载哪个 .so。
 *
 * <p>以前这些事实散在 8 个文件里 —— 6 份平台列表、11 处 "ARCADE".equals()， 而且已经漂了：BIOS 名单一份 8 个、一份 2 个；ROM 后缀一份 8 个、一份
 * 7 个； 设置页统计封面时干脆把街机漏掉了。
 *
 * <p>刻意不放在这里的东西：怎么从 archive.org 下、封面在 libretro 里叫什么。 那是「哪个内容源」的知识，属于 provider，换成别的源时平台表不该动。
 */
public final class Platform {
    public static final Platform FC = new Platform("FC", R.string.platform_fc, false, "nesmain");
    public static final Platform SFC =
            new Platform("SFC", R.string.platform_sfc, false, "snesmain");
    public static final Platform MD = new Platform("MD", R.string.platform_md, false, "mdmain");

    /** 街机的内核不走 coreLib()：bridge 自己 dlopen libfba.so。 */
    public static final Platform ARCADE =
            new Platform("ARCADE", R.string.platform_arcade, true, null);

    /**
     * Flash 小游戏：App 自己不跑，交给外部运行时（{@code com.gamebox.runtime.flash}）。 没有内核 .so、不参与 BIOS/封面刮削；键位等默认值在
     * feed 的 controls 里（ADR-0011）。
     */
    public static final Platform FLASH =
            new Platform("FLASH", R.string.platform_flash, false, null, true);

    /** 界面上的顺序（大厅 tab 就按这个来）。 */
    private static final Platform[] ALL = {FC, SFC, MD, ARCADE, FLASH};

    /** 有封面可刮的平台。街机没有，所以设置页「重新刮削」不能连它一起清库。 */
    private static final Platform[] CONSOLES = {FC, SFC, MD};

    /** 可玩的 ROM 后缀。街机实际只认驱动 zip，这里没有额外收紧，保持原来的判定。 */
    private static final String[] ROM_EXTS = {
        ".zip", ".nes", ".fds", ".sfc", ".smc", ".md", ".gen", ".bin", ".swf"
    };

    /** 街机 BIOS：驱动要用，但本身不能当游戏玩。assets/bios 里有的会在启动时拷进 ROM 目录。 */
    private static final String[] ARCADE_BIOS = {
        "neogeo", "pgm", "nmk004", "skns", "decocass", "cdimono1", "cdimono2", "cdibios"
    };

    /** "FC"。同时是 ROM 目录名、Intent extra 的值、GameDb 的文件名。 */
    public final String id;

    /** 界面上的名字（资源 id，跟随设备语言）。 */
    public final int labelRes;

    public final boolean arcade;

    /** 这个平台由外部 App 跑（现在只有 FLASH）：App 只负责拼启动请求，不加载内核。 */
    public final boolean external;

    private final String coreLib;

    private Platform(String id, int labelRes, boolean arcade, String coreLib) {
        this(id, labelRes, arcade, coreLib, false);
    }

    private Platform(String id, int labelRes, boolean arcade, String coreLib, boolean external) {
        this.id = id;
        this.labelRes = labelRes;
        this.arcade = arcade;
        this.coreLib = coreLib;
        this.external = external;
    }

    public static Platform[] all() {
        return ALL.clone();
    }

    public static Platform[] consoles() {
        return CONSOLES.clone();
    }

    public static int count() {
        return ALL.length;
    }

    public static Platform at(int index) {
        return ALL[index];
    }

    /** 按 id 找平台；认不出来返回 null，让调用方自己决定怎么兜底。 */
    public static Platform of(String id) {
        if (id != null) {
            for (Platform p : ALL) if (p.id.equals(id)) return p;
        }
        return null;
    }

    /** 主机平台的内核 .so 名（System.loadLibrary 用）；街机返回 null。 */
    public String coreLib() {
        return coreLib;
    }

    /** 这个名字的 ROM 是不是这个平台能玩的。 */
    public boolean acceptsRom(String fileName) {
        if (fileName == null) return false;
        String n = fileName.toLowerCase();
        for (String ext : ROM_EXTS) if (n.endsWith(ext)) return true;
        return false;
    }

    /** 这个 rom base 名是不是 BIOS（驱动要用，不该出现在海报墙上）。 */
    public boolean isBios(String romBase) {
        if (!arcade || romBase == null) return false;
        for (String b : ARCADE_BIOS) if (b.equalsIgnoreCase(romBase)) return true;
        return false;
    }

    /** 需要拷进 ROM 目录的 BIOS 名（不带 .zip）。非街机返回空数组。 */
    public String[] biosNames() {
        return arcade ? ARCADE_BIOS.clone() : new String[0];
    }

    @Override
    public String toString() {
        return id;
    }
}
