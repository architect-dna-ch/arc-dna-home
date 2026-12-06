package ch.architectdna.mirror;

/**
 * Wire format. The tablet listens, the phone connects out to it (a phone's own hotspot blocks
 * connections coming in, but not going out).
 *   phone → tablet: int MAGIC, int width, int height, then packets [byte type][int len][bytes]
 *   tablet → phone: [byte type] + payload (touch: byte action, float x, float y — 0..1 of the screen;
 *                   text: UTF string; key: byte code)
 */
final class Proto {
    static final int PORT = 27183;
    static final int MAGIC = 0x4152434D;      // "ARCM"
    static final byte CONFIG = 1, FRAME = 2;
    static final byte TOUCH = 10, TEXT = 11, KEY = 12;
    static final byte DOWN = 0, MOVE = 1, UP = 2;
    static final byte K_BACK = 1, K_HOME = 2, K_RECENTS = 3, K_DIM = 4, K_DEL = 5, K_ENTER = 6;
    private Proto() { }
}
