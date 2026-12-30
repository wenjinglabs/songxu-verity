package cn.songxu.verity.display;
import java.nio.file.Path;
public class HudProbe {
    private final HudLink link;
    public HudProbe(Path path) { link = new HudLink(path); }
    public void start() { link.start(); }
    public boolean waiting() {
        var f = link.current;
        return f.host() && !f.ready() && f.code().isEmpty() && f.caption().equals("字幕");
    }
    public boolean ready(String value) {
        var f = link.current;
        return f.ready() && f.code().equals(value) && f.caption().isEmpty();
    }
    public boolean joining(int port) {
        var f=link.current;
        return f.phase().equals("join") && f.joinPort()==port && !f.ready() && f.code().isEmpty() && !f.host();
    }
    public boolean publish() {
        var f=link.current;
        return f.phase().equals("publish") && f.host() && !f.ready() && f.joinPort()==0;
    }
    public boolean guest() {
        var f = link.current;
        return f.phase().equals("guest") && !f.host() && f.code().isEmpty();
    }
    public boolean empty() { return link.current == HudLink.EMPTY; }
}
