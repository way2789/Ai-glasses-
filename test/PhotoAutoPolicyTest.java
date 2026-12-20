import com.way2789.aiglass.core.PhotoAutoPolicy;
import com.way2789.aiglass.core.PhotoAutoPolicy.Mode;

/** Host-JVM tests for v1.3 photo auto-forward mode cycling. */
public class PhotoAutoPolicyTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        check(PhotoAutoPolicy.fromName(null) == Mode.AUTO_DESCRIBE, "default AUTO_DESCRIBE");
        check(PhotoAutoPolicy.fromName("bogus") == Mode.AUTO_DESCRIBE, "unknown falls back to AUTO_DESCRIBE");
        check(PhotoAutoPolicy.fromName("OFF") == Mode.OFF, "parse OFF");
        check(PhotoAutoPolicy.fromName("AUTO_TRANSLATE") == Mode.AUTO_TRANSLATE, "parse AUTO_TRANSLATE");

        check(PhotoAutoPolicy.next(Mode.AUTO_DESCRIBE) == Mode.AUTO_TRANSLATE, "cycle describe -> translate");
        check(PhotoAutoPolicy.next(Mode.AUTO_TRANSLATE) == Mode.OFF, "cycle translate -> off");
        check(PhotoAutoPolicy.next(Mode.OFF) == Mode.AUTO_DESCRIBE, "cycle off -> describe");

        check(PhotoAutoPolicy.label(Mode.OFF).equals("끄기"), "label off");
        check(PhotoAutoPolicy.label(Mode.AUTO_DESCRIBE).equals("자동 설명"), "label describe");
        check(PhotoAutoPolicy.label(Mode.AUTO_TRANSLATE).equals("자동 번역"), "label translate");

        check(!PhotoAutoPolicy.shouldAutoSend(Mode.OFF), "off must not send");
        check(PhotoAutoPolicy.shouldAutoSend(Mode.AUTO_DESCRIBE), "describe sends");
        check(PhotoAutoPolicy.shouldAutoSend(Mode.AUTO_TRANSLATE), "translate sends");

        check(PhotoAutoPolicy.promptKey(Mode.AUTO_DESCRIBE).equals("DESCRIBE"), "prompt key describe");
        check(PhotoAutoPolicy.promptKey(Mode.AUTO_TRANSLATE).equals("TRANSLATE"), "prompt key translate");
        check(PhotoAutoPolicy.promptKey(Mode.OFF).equals("NONE"), "prompt key off");

        System.out.println("PhotoAutoPolicyTest OK");
    }
}
