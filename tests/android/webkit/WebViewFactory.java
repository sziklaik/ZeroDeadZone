package android.webkit;
public class WebViewFactory {
  public static Object getProvider() { return new WebView.FakeProvider(); }
}
