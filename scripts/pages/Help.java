package cn.songxu.pages.live;

import cn.songxu.pages.PageProgram;

/** Example independent release. Keep newcomer guidance, move multiplayer before movement. */
public final class Help implements PageProgram {
    public String[][] build(String route, String[][] defaults) {
        String[] room = defaults[5];
        System.arraycopy(defaults, 2, defaults, 3, 3);
        defaults[2] = new String[]{ "info", "和朋友一起玩", room[2] };
        return defaults;
    }
}
