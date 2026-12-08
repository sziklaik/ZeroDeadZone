package android.webkit;
public class WebView extends android.view.ViewGroup {
    private Object mProvider;
    public WebView(android.content.Context context) {
        super(context);
        mProvider = new FakeProvider();
    }
    public static final class FakeProvider {}
}
