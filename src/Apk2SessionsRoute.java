import java.lang.annotation.Annotation;

/** Navigation route of the local session list below the API mode page. Serialized like Apk2Route. */
@ju9
public final class Apk2SessionsRoute {
    public static final Apk2SessionsRoute INSTANCE = new Apk2SessionsRoute();
    private static Object serializer;

    private Apk2SessionsRoute() {}

    public final yc6 serializer() {
        if (serializer == null) {
            serializer = new vb4("local.apk2.apimode.ApiSessionsRoute", INSTANCE, new Annotation[0]);
        }
        return (yc6) serializer;
    }
}
