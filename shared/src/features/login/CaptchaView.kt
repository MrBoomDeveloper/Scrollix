package com.mrboomdev.scrollix.features.login

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Renders a provider captcha and reports the token it produces.
 *
 * Android shows the widget in an embedded browser; platforms without a web
 * view fall back to an explanatory message instead of pretending to support
 * the check.
 */
@Composable
expect fun CaptchaView(
    url: String,
    enabled: Boolean,
    onToken: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
)

/**
 * Wrapper page for provider captcha widgets.
 *
 * The VK not-a-robot check is not a plain page that can be framed: its iframe
 * waits for the VK ID Captcha SDK to send it a show command, so a bare iframe
 * stays empty. The page therefore loads VK's own loader and lets the SDK mount
 * the widget and resolve the success token.
 *
 * The wrapper is served under the provider origin because the widget reports
 * its result to the origin it was created for, and the SDK reads that origin
 * from the document.
 */
internal fun captchaPage(link: String): String {
    val escapedLink = link
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")

    return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
          <style>
            html, body { margin: 0; padding: 0; height: 100%; background: transparent; }
          </style>
        </head>
        <body>
          <script src="https://static.vk.ru/captchaSDK/loader/1/umd/index.js"></script>
          <script>
            (function () {
              function deliver(token) {
                window.__scrollixCaptchaToken = token;
                try {
                  if (window.ScrollixCaptcha && ScrollixCaptcha.onToken) {
                    ScrollixCaptcha.onToken(token);
                  }
                } catch (ignored) {}
              }

              function fail(message) {
                window.__scrollixCaptchaError = message;
                try {
                  if (window.ScrollixCaptcha && ScrollixCaptcha.onError) {
                    ScrollixCaptcha.onError(message);
                  }
                } catch (ignored) {}
              }

              // Kept for the desktop build, which cannot receive callbacks from
              // the page and polls these globals instead.
              window.__scrollixCaptchaMessages = [];

              function start() {
                if (!window.vkidCaptcha) {
                  fail('The captcha SDK could not be loaded');
                  return;
                }

                window.vkidCaptcha.then(function (sdk) {
                  var widget = new sdk.CaptchaWidget();

                  widget.show({
                    link: "$escapedLink",
                    // Older loader builds read the deprecated name only.
                    iframeSrc: "$escapedLink",
                    container: document.body,
                    view: 'popup',
                    scheme: 'dark',
                    lang: 'ru'
                  }).then(function (token) {
                    deliver(String(token));
                  }).catch(function (error) {
                    fail('The captcha could not be completed: ' + error);
                  });
                }).catch(function (error) {
                  fail('The captcha SDK could not be loaded: ' + error);
                });
              }

              if (document.readyState === 'complete') {
                start();
              } else {
                window.addEventListener('load', start);
              }
            })();
          </script>
        </body>
        </html>
    """.trimIndent()
}
