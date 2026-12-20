package org.json;

/** Host-JVM test shim of Android's built-in org.json.JSONException (test classpath only). */
public class JSONException extends Exception {
    public JSONException(String message) {
        super(message);
    }
}
