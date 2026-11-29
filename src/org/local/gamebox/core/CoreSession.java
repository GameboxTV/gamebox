package org.local.gamebox.core;

/**
 * 一个内核会话。
 *
 * 界面只认这条接口：启动、跑一帧、拿纹理、吃按键、存档。至于这个内核是
 * 小鸡的主机核还是 FBA 的 bridge、它要 dlopen 什么、它认什么按键、它的帧缓冲
 * 长什么形状，都关在 adapter 里。
 *
 * 以前这些都写在 EmuActivity 里，用 `if (arcade)` 分叉，一共 12 处。
 */
public interface CoreSession {

    /** 载入并初始化内核，然后载入 rom。false = 这个 rom 跑不起来。 */
    boolean start();

    /** 推进一帧（含音频）。必须在这一帧的其它操作之前调用。 */
    void runFrame();

    /** 当前帧的 GL 纹理 id。GL 线程调用。 */
    int textureId();

    /** 显示用的源画面宽度。竖屏板已经换过轴。 */
    int displayWidth();

    int displayHeight();

    /**
     * 4 个顶点的纹理坐标，顺序和渲染器的顶点顺序一致：
     * 0=(x1,y0) 1=(x1,y1) 2=(x0,y0) 3=(x0,y1)。
     *
     * 每个内核的帧缓冲形状不一样（主机核是正方形一块，FBA 是固定 1024x512
     * 里用左上角一块，竖屏板还要转），所以坐标由 adapter 给。
     */
    void textureCoords(float[] out8);

    /** 吃一个原始 Android 按键码。返回 false = 这个键不归内核管。 */
    boolean key(int player, int code, boolean down);

    void pause(boolean on);

    void saveState();

    void loadState();

    void restart();

    void unload();

    /** 方向模式说明（只有街机的竖屏板才有这个选项）；null = 不支持。 */
    String directionModeLabel();

    /** 切到下一种方向模式，返回新的说明。 */
    String cycleDirectionMode();
}
