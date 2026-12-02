package org.local.gamebox.provider;

/**
 * 内容源接线处：加一个来源只改这个类。
 *
 * <p>这里不再有 attach(Context) —— context 由 App 放在那里，谁需要谁取。 也不再按「一个供应商一个对象」去硬塞两条不相干的能力： ROM 来源和封面来源是两条
 * seam。
 */
public class ProviderRegistry {
    private static final RomSource ROM = new FeedRomSource();
    private static final CoverSource COVER = new FeedCoverSource();

    /** ROM 来源：读当前内容源（默认官方源或自定义订阅）。 */
    public static RomSource rom() {
        return ROM;
    }

    /** 封面来源：地址来自 feed 的 cover（ADR-0001 更正）。 */
    public static CoverSource cover() {
        return COVER;
    }
}
