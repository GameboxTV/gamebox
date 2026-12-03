package org.local.gamebox;

import java.io.IOException;

/**
 * 带分类的失败。
 *
 * <p>{@link Kind} 给界面取文案（本地化），{@code getMessage()} 只给日志 —— 界面永远不显示原始消息， 见 CONTRIBUTING 的「文案与日志」。
 */
public class Fail extends IOException {
    private static final long serialVersionUID = 1L;

    public enum Kind {
        /** 连不上、超时、TLS 失败。 */
        NETWORK,
        /** 地址上没有这个文件（404）。 */
        NOT_FOUND,
        /** 拿到的目录/清单不能用（格式不对、一个平台都没有）。 */
        BAD_FEED,
        /** 下到的内容不完整或对不上（大小、crc、空文件）。 */
        VERIFY,
        /** 本地读写失败。 */
        IO,
        /** 用户填的地址不合法（空、重复、格式不对）。 */
        BAD_INPUT
    }

    public final Kind kind;

    public Fail(Kind kind, String detail) {
        super(detail);
        this.kind = kind;
    }

    public Fail(Kind kind, String detail, Throwable cause) {
        super(detail, cause);
        this.kind = kind;
    }

    /** 这个失败该给用户看哪句话。 */
    public static int textOf(Throwable t) {
        if (t instanceof Fail) {
            switch (((Fail) t).kind) {
                case NETWORK:
                    return R.string.fail_network;
                case NOT_FOUND:
                    return R.string.fail_not_found;
                case BAD_FEED:
                    return R.string.fail_bad_feed;
                case VERIFY:
                    return R.string.fail_verify;
                case BAD_INPUT:
                    return R.string.fail_bad_address;
                default:
                    break;
            }
        }
        return R.string.fail_io;
    }

    /** 包一层；已经是 Fail 就原样返回。 */
    public static Fail of(Kind kind, Throwable t) {
        return t instanceof Fail ? (Fail) t : new Fail(kind, String.valueOf(t), t);
    }
}
