package cn.songxu.pages;

/** ABI 1. No Compose, Android or obfuscated engine types may cross this interface. */
public interface PageProgram {
    String[][] build(String route, String[][] defaults);
}
