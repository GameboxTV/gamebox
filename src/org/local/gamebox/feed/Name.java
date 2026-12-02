package org.local.gamebox.feed;

/**
 * 名字的折叠与排序键。
 *
 * <p>搬到 feed 包里来，是因为「怎么搜一个游戏」现在只有一处：规范名 + 本地化名。 以前 RomIndex 一套（主机）、DownloadActivity
 * 里又抄一套（街机，多认中文名）， 两套的排序规则还不一样。
 */
final class Name {
    private Name() {}

    /** 折叠：小写，只留字母数字（CJK 保留）。空格与标点在折叠后消失，所以「snowbros」也能命中。 */
    static String fold(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    /** 基名：第一个 "(" 之前的部分，即「不带地区/版本标签的标题」。 */
    static String baseTitle(String name) {
        int p = name.indexOf('(');
        return (p > 0 ? name.substring(0, p) : name).trim();
    }

    /** 查询词的各段是否按顺序出现在 s 里。 */
    static boolean tokensInOrder(String s, String[] terms) {
        String fs = fold(s);
        int at = 0;
        for (String t : terms) {
            String ft = fold(t);
            if (ft.length() == 0) continue;
            int i = fs.indexOf(ft, at);
            if (i < 0) return false;
            at = i + ft.length();
        }
        return true;
    }

    /**
     * 一条条目的命中分数，-1 = 不命中。越小越靠前。
     *
     * <p>强命中（0–25）看「身份」：基名、基名前缀、本地化名。弱命中都是子串。 长度进低位，让短名排在长名前面（"Contra" 不该被 "Contra Force" 压住）。
     *
     * <p>生成期已经滤过正版（ADR-0006），所以这里没有「盗版/测试版下沉」那一档 —— 那套字符串猜测（isJunk）删掉了。
     */
    static int rank(FeedGame g, String cn, String foldedQuery, String[] terms) {
        String fn = fold(g.name);
        String fcn = cn == null ? "" : fold(cn);
        boolean hit = false;
        for (String t : terms) {
            String ft = fold(t);
            if (ft.length() == 0) continue;
            if (!fn.contains(ft) && !fcn.contains(ft)) return -1;
            hit = true;
        }
        if (!hit && foldedQuery.length() == 0) return -1;

        int score;
        if (fold(baseTitle(g.name)).equals(foldedQuery)) score = 0;
        else if (fcn.length() > 0 && fcn.equals(foldedQuery)) score = 5;
        else if (fold(baseTitle(g.name)).startsWith(foldedQuery)) score = 10;
        else if (fcn.length() > 0 && fcn.startsWith(foldedQuery)) score = 15;
        else if (fn.startsWith(foldedQuery)) score = 20;
        else if (tokensInOrder(g.name, terms) || (cn != null && tokensInOrder(cn, terms)))
            score = 25;
        else score = 40;
        return score * 1000 + Math.min(999, g.name.length());
    }
}
