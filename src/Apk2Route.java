import java.lang.annotation.Annotation;

/**
 * Navigation route of the API mode settings page. kotlinx.serialization finds object serializers
 * through the static INSTANCE field and a public serializer() method returning KSerializer (yc6).
 */
@ju9
public final class Apk2Route {
    public static final Apk2Route INSTANCE = new Apk2Route();
    private static Object serializer;

    private Apk2Route() {}

    public final yc6 serializer() {
        if (serializer == null) {
            serializer = new vb4("local.apk2.apimode.ApiModeRoute", INSTANCE, new Annotation[0]);
        }
        return (yc6) serializer;
    }
}
