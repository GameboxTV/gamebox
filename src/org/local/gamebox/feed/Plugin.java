package org.local.gamebox.feed;

/** 清单里的一个外部运行时组件（现在只有 Flash）。见 docs/feed.md §3.1、docs/runtime-protocol.md。 */
public final class Plugin {
    /** 组件标识，宿主按需取：`flash`。 */
    public String id;

    /** 目标包名。查「装没装」「装的几版」用它。 */
    public String pkg;

    /** 整数版本号，语义同 Android versionCode。宿主只要求 已装 >= 这个值。 */
    public int version;

    /** 按顺序试的镜像。 */
    public String[] urls;

    /** 容器字节数 / CRC32，下完先核大小再核内容。 */
    public long size;

    public String crc32;

    /** 可选：abi / minSdk，不满足就别提示安装。 */
    public String abi;

    public int minSdk;

    /** 这台机器能不能装这个组件（只看 abi/minSdk 这类硬条件）。 */
    public boolean runnableOn(int deviceSdk, String deviceAbi) {
        if (minSdk > 0 && deviceSdk < minSdk) return false;
        return abi == null || abi.length() == 0 || abi.equals(deviceAbi);
    }
}
