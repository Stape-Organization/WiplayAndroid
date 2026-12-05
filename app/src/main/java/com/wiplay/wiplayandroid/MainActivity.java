package com.wiplay.wiplayandroid;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import androidx.webkit.WebViewFeature;
import androidx.webkit.ProxyController;
import androidx.webkit.ProxyConfig;

public class MainActivity extends AppCompatActivity {
    private WebView mWebView;
    private ImageView cargando;
    private ProgressBar progressBar;
    private View progressView;
    private Button backButton;

    // Pantalla propia de "sin conexion" en lugar de la de error de Android
    private View sinConexion;
    private TextView sinConexionTitulo;
    private TextView sinConexionTexto;
    private Button botonAjustes;
    private String urlFallida;
    private boolean errorEnCarga = false;
    private ConnectivityManager.NetworkCallback avisoRed;

    private ValueCallback<Uri[]> mUploadMessage;
    private WebChromeClient.FileChooserParams mFileChooserParams;
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1;
    private static final String PERMISO_NOTIFICACIONES = "android.permission.POST_NOTIFICATIONS";
    private final static int FILECHOOSER_RESULTCODE=1;

    // This is the callback that tells the WebView which file was selected
    private ValueCallback<Uri[]> mFilePathCallback;

    // This is just a unique ID number to identify the photo picker result
    private final static int REQUEST_CODE_FILE_PICKER = 1001;

    private String URL;
    // Identificador de la app en el backend (parametro osApp). Es el app id de OneSignal que
    // tenia cada flavor: se conserva aunque el push ya vaya por Firebase directamente.
    private String ONESIGNAL_ID;

    // MainActivity visible: PushService le avisa cuando Firebase cambia el token
    static MainActivity activa;

    // Estado del WebView guardado antes de que Android cerrara la activity (ver onSaveInstanceState)
    private Bundle estadoGuardado;

    private String DOMAIN;

    private FusedLocationProviderClient locationClient;

    private Boolean paginaCargada = false;

    private Location locationTemporal;

    private LocationRequest locationRequest;
    private LocationCallback locationCallback;

    private Handler handler = new Handler();
    private Runnable sendLocationRunnable = new Runnable() {
        @Override
        public void run() {
            Log.d("Thread", "CCM - Sending: " + locationTemporal + " - " + paginaCargada);
            if (locationTemporal != null && paginaCargada) {
                sendLocationToWebView(locationTemporal.getLatitude(), locationTemporal.getLongitude());
                // Programa el siguiente envío en una hora
                handler.postDelayed(this, 1000 * 60 * 60);
            } else {
                //Si no hemos enviado, paramos durante 5 segundos solo
                handler.postDelayed(this, 1000 * 5);
            }
        }
    };

    // Boton atras. Va por OnBackPressedDispatcher: con targetSdk 36, Android 16 ya no llama a
    // onBackPressed() y el atras cerraba la app.
    //  - En una pagina de fuera (popup, PDF, pasarela, web externa) se vuelve atras en el
    //    historial del WebView, o a la web si no hay historial.
    //  - En la web propia primero se cierra el modal abierto y, si no hay, se usa tabBack() de
    //    la web. tabBack() no devuelve nada: antes eso se tomaba como "no existe" y ademas se
    //    hacia goBack(), con lo que cada pulsacion retrocedia dos veces y acababa en otro sitio.
    //  - Sin historial de pestanas, pero con historial del WebView, se hace goBack().
    // La app no se cierra nunca con el boton atras (comportamiento de siempre).
    private static final String JS_ATRAS =
            "(function (historial) {" +
            "  try {" +
            "    var $ = window.jQuery;" +
            "    if (window.Swal && Swal.isVisible && Swal.isVisible()) { Swal.close(); return 'modal'; }" +
            "    if ($) {" +
            "      var m = $('.modal.show, .modal.in').last();" +
            "      if (m.length && m.modal) { m.modal('hide'); return 'modal'; }" +
            "    }" +
            "  } catch (e) {}" +
            "  if (typeof tabBack !== 'function') return 'historial';" +
            "  if (historial && (typeof tabHistory === 'undefined' || tabHistory.length === 0)) return 'historial';" +
            "  tabBack(); return 'tab';" +
            "})(%s)";

    private void atras() {
        if (mWebView == null) {
            return;
        }
        if (sinConexion != null && sinConexion.getVisibility() == View.VISIBLE) {
            // Atras desde la pantalla sin conexion: a la pagina anterior si la hay
            ocultarSinConexion();
            if (mWebView.canGoBack()) {
                mWebView.goBack();
            }
            return;
        }
        String actual = mWebView.getUrl();
        if (actual == null || !esDominioPropio(actual)) {
            if (mWebView.canGoBack()) {
                mWebView.goBack();
            } else {
                mWebView.loadUrl(URL + "?app=true&version=" + BuildConfig.VERSION_NAME + parametrosSuscripcion());
            }
            return;
        }
        boolean historial = mWebView.canGoBack();
        mWebView.evaluateJavascript(String.format(JS_ATRAS, historial), valor -> {
            if ("\"historial\"".equals(valor) && mWebView.canGoBack()) {
                mWebView.goBack();
            }
        });
    }

    private void handleIncomingDeepLink(Intent intent) {
        if (intent == null) return;

        Uri data = intent.getData();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && data != null) {
            String incomingUrl = data.toString();
            Log.i("DeepLink", "Incoming URL: " + incomingUrl);

            if (mWebView != null) {
                mWebView.loadUrl(incomingUrl);
            }
        } else if (urlDePush(intent) != null && mWebView != null) {
            mWebView.loadUrl(urlDePush(intent));
        }
    }

    // Al pulsar un push el "url" llega en los extras: en segundo plano lo pone el sistema con
    // los data del mensaje, en primer plano el PendingIntent que monta PushService.
    private static String urlDePush(Intent intent) {
        String url = intent != null ? intent.getStringExtra("url") : null;
        return url != null && (url.startsWith("https://") || url.startsWith("http://")) ? url : null;
    }

    // Lo que hay que abrir si la app se ha lanzado desde un enlace o un push; null si no
    private String urlEntrante() {
        Intent intent = getIntent();
        if (intent.getData() != null) {
            return intent.getData().toString();
        }
        return urlDePush(intent);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Log.i("DeepLink", "onNewIntent action=" + intent.getAction() + " data=" + intent.getData());
        setIntent(intent);
        handleIncomingDeepLink(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i("onCreate", "CCM - Init");

        URL = getString(R.string.app_url);
        DOMAIN = getString(R.string.app_intent);
        ONESIGNAL_ID = getString(R.string.app_onesignal_id);

        setContentView(R.layout.activity_main);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                atras();
            }
        });
        estadoGuardado = savedInstanceState;

        //ECM 09/01/2026
        //Intent desde fuera
        Log.i("DeepLink", "onCreate action=" + getIntent().getAction() + " data=" + getIntent().getData());
        handleIncomingDeepLink(getIntent());

        PushService.crearCanal(this);
        pedirTokenPush();

        mWebView = findViewById(R.id.webview);
        cargando = findViewById(R.id.logo);
        progressBar = findViewById(R.id.progressBar);
        progressView = findViewById(R.id.progressView);
        backButton = findViewById(R.id.backButton);
        prepararSinConexion();
        System.out.println("CCMNEW - progressBar" + progressBar + " - " + backButton + " - " + mWebView);

        String principalColor = getResources().getString(R.string.principal_color);
        String secondaryColor = getResources().getString(R.string.secondary_color);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(Color.parseColor(secondaryColor)));
        progressBar.setIndeterminate(true);
        ObjectAnimator progressAnimator = ObjectAnimator.ofInt(progressBar, "progress", 0, 100);
        progressAnimator.setInterpolator(new LinearInterpolator());
        progressAnimator.start();

        mostrarSplash();

        backButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mWebView.canGoBack()) {
                    mWebView.goBack();
                }
            }
        });

        // Permitir la descarga de documentos desde WEBVIEW
        mWebView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                ocultarSplash();
                String nombre = URLUtil.guessFileName(url, contentDisposition, mimeType);
                // DownloadManager solo acepta http(s): con blob: o data: (PDFs que genera la web)
                // lanzaba IllegalArgumentException y la app se cerraba.
                if (url.startsWith("blob:")) {
                    mWebView.evaluateJavascript(String.format(JS_DESCARGAR_BLOB,
                            JSONObject.quote(url), JSONObject.quote(nombre)), null);
                    return;
                }
                if (url.startsWith("data:")) {
                    guardarDataUrl(url, nombre);
                    return;
                }
                try {
                    DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                    request.setMimeType(mimeType);
                    String cookies = CookieManager.getInstance().getCookie(url);
                    request.addRequestHeader("cookie", cookies);
                    request.addRequestHeader("User-Agent", userAgent);
                    request.setDescription("Descarregant fitxer...");
                    request.setTitle(nombre);
                    request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nombre);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    dm.enqueue(request);
                    Toast.makeText(getApplicationContext(), "Descarregant fitxer", Toast.LENGTH_LONG).show();
                } catch (RuntimeException e) {
                    Log.e("Descarga", "No se ha podido descargar " + url, e);
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (ActivityNotFoundException sinApp) {
                        Toast.makeText(getApplicationContext(), "No s'ha pogut descarregar el fitxer", Toast.LENGTH_LONG).show();
                    }
                }
            }
        });

        // Enable Javascript
        WebSettings webSettings = mWebView.getSettings();
        webSettings.setUserAgentString("Mozilla/5.0 (Linux; Android 10; VOG-L29) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.5359.79 Mobile Safari/537.36 OPR/63.3.3216.58675");
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true); // ✅ enables localStorage
        webSettings.setBuiltInZoomControls(true);
        webSettings.setTextZoom(90);
        webSettings.setAllowFileAccess(true);
        webSettings.setGeolocationEnabled(true);
        mWebView.addJavascriptInterface(new PuenteQr(), "WiplayQr");
        mWebView.addJavascriptInterface(new PuenteDescarga(), "WiplayDescarga");

        CookieManager.getInstance().setAcceptCookie(true);
        if(android.os.Build.VERSION.SDK_INT >= 21) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(mWebView, true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        if (BuildConfig.DEBUG && !BuildConfig.PROXY_LOCAL.isEmpty()
                && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            // Solo en debug con -PurlLocal: todo el trafico del WebView pasa por el proxy del
            // Mac para llegar a *.localhost. removeImplicitRules hace que localhost tambien
            // vaya por el proxy (por defecto Chromium nunca lo envia a un proxy).
            ProxyConfig proxyConfig = new ProxyConfig.Builder()
                    .addProxyRule(BuildConfig.PROXY_LOCAL)
                    .removeImplicitRules()
                    .build();
            ProxyController.getInstance().setProxyOverride(proxyConfig, Runnable::run, this::cargarInicio);
            Log.i("ProxyLocal", "WebView por el proxy " + BuildConfig.PROXY_LOCAL + " hacia " + URL);
        } else {
            cargarInicio();
        }

        /**
         * Configuración de la geolocalizacion
         */
        locationClient = LocationServices.getFusedLocationProviderClient(this);
        pedirPermisos();
        startLocationUpdates();
        handler.post(sendLocationRunnable);
        configLoader();

        /**
         * Configuración de las notificaciones. Desde Android 13 se piden con el permiso (en
         * pedirPermisos); antes no hay permiso y, si estan desactivadas, se abren los ajustes.
         */
        if (Build.VERSION.SDK_INT < 33 && !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            // Las notificaciones no están habilitadas, abrir la configuración de la aplicación
            Intent intent2 = new Intent();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent2.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent2.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP){
                intent2.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
                intent2.putExtra("app_package", getPackageName());
                intent2.putExtra("app_uid", getApplicationInfo().uid);
            } else {
                intent2.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent2.setData(Uri.fromParts("package", getPackageName(), null));
            }
            startActivity(intent2);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        // Si Android cierra la app mientras se esta en otra (camara, WhatsApp, un PDF...), al
        // volver se recupera la pagina en la que estaba en lugar de empezar en la home.
        if (mWebView != null) {
            mWebView.saveState(outState);
        }
    }

    private void cargarInicio() {
        if (estadoGuardado != null && urlEntrante() == null && mWebView.restoreState(estadoGuardado) != null) {
            estadoGuardado = null;
            return;
        }
        estadoGuardado = null;
        String entrante = urlEntrante();
        if (entrante != null) {
            // Si hemos interceptado alguna petición o venimos de pulsar un push
            mWebView.loadUrl(entrante);
        } else {
            // Sino pintamos el acceso por defecto. Si ya tenemos token de push se manda en cada
            // arranque (no solo cuando cambia): asi el servidor lo vuelve a asociar al usuario
            // con sesion iniciada aunque otro dispositivo lo haya sustituido.
            System.out.println("Loading URL: " + this.URL);
            mWebView.loadUrl(this.URL + "?app=true&version=" + BuildConfig.VERSION_NAME + parametrosSuscripcion());
        }
    }

    private String parametrosSuscripcion() {
        String token = PushService.tokenGuardado(this);
        if (token == null) {
            return "";
        }
        // osApp identifica la app en el backend (un usuario puede tener la de Wiplay y la de su
        // club) y pushApp es el paquete, para enviar con el proyecto de Firebase que toca.
        return "&pushToken=" + Uri.encode(token) + "&pushPlatform=android"
                + "&osApp=" + ONESIGNAL_ID + "&pushApp=" + getPackageName();
    }

    private void pedirTokenPush() {
        if (FirebaseApp.getApps(this).isEmpty()) {
            // Flavor compilado sin google-services.json: la app funciona igual, pero sin push
            Log.w("Push", "Sin Firebase configurado para " + getPackageName() + ": no hay push");
            return;
        }
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(tarea -> {
            if (!tarea.isSuccessful() || tarea.getResult() == null) {
                Log.w("Push", "No se ha podido obtener el token de Firebase", tarea.getException());
                return;
            }
            tokenRecibido(tarea.getResult());
        });
    }

    // Token nuevo o distinto del guardado: se recarga la web para que el servidor lo asocie
    // al usuario. Si la app se abrio con un enlace o un push se respeta esa pagina.
    void tokenRecibido(String token) {
        if (token.equals(PushService.tokenGuardado(this))) {
            return;
        }
        PushService.guardarToken(this, token);
        runOnUiThread(() -> {
            if (mWebView == null) {
                return;
            }
            String entrante = urlEntrante();
            if (entrante != null) {
                mWebView.loadUrl(entrante);
            } else {
                Log.i("Push", "Asociando token de push (app " + ONESIGNAL_ID + ")");
                mWebView.loadUrl(URL + "?app=true&version=" + BuildConfig.VERSION_NAME + parametrosSuscripcion());
            }
        });
    }

    // Ubicacion y, desde Android 13, notificaciones, en una sola peticion: dos peticiones
    // seguidas se pisan y la segunda no llega a mostrarse.
    private void pedirPermisos() {
        java.util.List<String> faltan = new java.util.ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            faltan.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, PERMISO_NOTIFICACIONES) != PackageManager.PERMISSION_GRANTED) {
            faltan.add(PERMISO_NOTIFICACIONES);
        }
        if (!faltan.isEmpty()) {
            ActivityCompat.requestPermissions(this, faltan.toArray(new String[0]), LOCATION_PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activa = this;
        // Al volver de Ajustes (o de activar los datos) con la pantalla sin conexion a la vista
        if (sinConexion != null && sinConexion.getVisibility() == View.VISIBLE) {
            reintentarCarga();
        }
    }

    @Override
    protected void onPause() {
        if (activa == this) {
            activa = null;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (avisoRed != null) {
            try {
                ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(avisoRed);
            } catch (RuntimeException ignorada) {
                // ya estaba dado de baja
            }
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE) {
            // La peticion puede llevar tambien el de notificaciones: se busca el de ubicacion
            for (int i = 0; i < permissions.length && i < grantResults.length; i++) {
                if (!android.Manifest.permission.ACCESS_FINE_LOCATION.equals(permissions[i])) {
                    continue;
                }
                if (grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                    System.out.println("LOCATION_PERMISSION_REQUEST_CODE - ACEPTADO");
                    startLocationUpdates();
                } else {
                    System.out.println("LOCATION_PERMISSION_REQUEST_CODE - DENEGADO");
                }
            }
        }
    }

    private void startLocationUpdates() {
        locationRequest = LocationRequest.create();
        locationRequest.setInterval(1000*60*60); // Intervalo de actualización deseado, e.g., 10 segundos
        locationRequest.setFastestInterval(10000); // La tasa más rápida en milisegundos en la que tu aplicación puede manejar actualizaciones
        locationRequest.setPriority(LocationRequest.PRIORITY_HIGH_ACCURACY);
        //locationRequest.setSmallestDisplacement(100); // Distancia mínima entre actualizaciones en metros, e.g., 100 metros

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(LocationResult locationResult) {
                if (locationResult == null) {
                    return;
                }
                for (Location location : locationResult.getLocations()) {
                    // Si la página ha cargado y la ubicación ha cambiado, envía la nueva ubicación al WebView
                    if (paginaCargada) {
                        sendLocationToWebView(location.getLatitude(), location.getLongitude());
                    }
                    locationTemporal = location;
                }
            }

        };

        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locationClient.getLastLocation().addOnSuccessListener(this, location -> {
                if (location != null) {
                    locationTemporal = location;
                    if (paginaCargada) {
                        sendLocationToWebView(location.getLatitude(), location.getLongitude());
                    }
                }
            });

            LocationServices.getFusedLocationProviderClient(this).requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
        }
        // Sin permiso no se pide aqui: lo pide pedirPermisos() junto con el de notificaciones,
        // y al concederlo se vuelve a llamar a este metodo.
    }

    private void stopLocationUpdates() {
        LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(locationCallback);
    }

    private void sendLocationToWebView(double lat, double lon) {
        Log.d("web", "CCM - Send location: " + this.paginaCargada);
        final String jsCode = "javascript:updateLatLon(" + lat + "," + lon + ");";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mWebView.evaluateJavascript(jsCode, null);
            }
        });
    }

    // Capturas del QR del carnet: mientras la web lo tiene abierto (CarnetQr.start ... stop,
    // en carnetQrRotatorio.jsp) la ventana lleva FLAG_SECURE, asi que no se puede hacer captura
    // ni grabar la pantalla, y en "recientes" sale en negro. Fuera del QR las capturas siguen
    // funcionando. Se engancha desde la app envolviendo CarnetQr, sin tocar la web; si la web
    // define CarnetQr despues de cargar (contenido por ajax), el setter lo envuelve al llegar.
    private static final String JS_ENGANCHE_QR =
            "(function () {" +
            "  if (window.__wiplayQr) return; window.__wiplayQr = true;" +
            "  function envolver(qr) {" +
            "    if (!qr || qr.__wiplay) return qr;" +
            "    var start = qr.start, stop = qr.stop, actual = null, arrancando = false;" +
            // start() llama antes a this.stop() para limpiar el anterior: ese stop no cierra nada
            "    qr.start = function (el) {" +
            "      arrancando = true;" +
            "      try { var r = start.apply(this, arguments); } finally { arrancando = false; }" +
            "      actual = el || true;" +
            "      try { WiplayQr.visible(true); } catch (e) {}" +
            "      return r;" +
            "    };" +
            // stop(el) de otro QR (la hoja de 'Acceso ahora') no para el que esta a la vista
            "    qr.stop = function (el) {" +
            "      var r = stop.apply(this, arguments);" +
            "      if (!arrancando && !(el && actual && el !== actual)) {" +
            "        actual = null;" +
            "        try { WiplayQr.visible(false); } catch (e) {}" +
            "      }" +
            "      return r;" +
            "    };" +
            "    qr.__wiplay = true; return qr;" +
            "  }" +
            "  var actual = envolver(window.CarnetQr);" +
            "  try {" +
            "    Object.defineProperty(window, 'CarnetQr', { configurable: true," +
            "      get: function () { return actual; }," +
            "      set: function (v) { actual = envolver(v); } });" +
            "  } catch (e) {}" +
            "})();";

    private class PuenteQr {
        @JavascriptInterface
        public void visible(boolean visible) {
            runOnUiThread(() -> protegerPantalla(visible));
        }
    }

    // Los blob: solo existen dentro de la pagina: se leen con JS y llegan en base64 al puente
    private static final String JS_DESCARGAR_BLOB =
            "(function (u, n) {" +
            "  fetch(u).then(function (r) { return r.blob(); }).then(function (b) {" +
            "    var f = new FileReader();" +
            "    f.onloadend = function () { WiplayDescarga.guardar(f.result, n); };" +
            "    f.readAsDataURL(b);" +
            "  }).catch(function (e) { WiplayDescarga.fallo(String(e)); });" +
            "})(%s, %s);";

    private class PuenteDescarga {
        @JavascriptInterface
        public void guardar(String dataUrl, String nombre) {
            runOnUiThread(() -> guardarDataUrl(dataUrl, nombre));
        }

        @JavascriptInterface
        public void fallo(String motivo) {
            Log.e("Descarga", "No se ha podido leer el blob: " + motivo);
            runOnUiThread(() -> Toast.makeText(getApplicationContext(),
                    "No s'ha pogut descarregar el fitxer", Toast.LENGTH_LONG).show());
        }
    }

    // Guarda un data:[mime][;base64],datos en Descargas y lo abre
    private void guardarDataUrl(String dataUrl, String nombre) {
        try {
            int coma = dataUrl.indexOf(',');
            String cabecera = dataUrl.substring(5, coma);
            String mime = cabecera.split(";")[0];
            if (mime.isEmpty()) mime = "application/octet-stream";
            byte[] datos = cabecera.endsWith(";base64")
                    ? android.util.Base64.decode(dataUrl.substring(coma + 1), android.util.Base64.DEFAULT)
                    : Uri.decode(dataUrl.substring(coma + 1)).getBytes("UTF-8");
            String extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (extension != null && !nombre.toLowerCase().endsWith("." + extension)) {
                nombre = nombre.replaceAll("\\.bin$", "") + "." + extension;
            }

            Uri guardado;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.content.ContentValues valores = new android.content.ContentValues();
                valores.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, nombre);
                valores.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
                valores.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                guardado = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores);
                try (java.io.OutputStream out = getContentResolver().openOutputStream(guardado)) {
                    out.write(datos);
                }
            } else {
                java.io.File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                dir.mkdirs();
                java.io.File fichero = new java.io.File(dir, nombre);
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(fichero)) {
                    out.write(datos);
                }
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                long id = dm.addCompletedDownload(nombre, nombre, true, mime,
                        fichero.getAbsolutePath(), datos.length, true);
                guardado = dm.getUriForDownloadedFile(id);
            }
            Toast.makeText(getApplicationContext(), "Fitxer desat a Baixades", Toast.LENGTH_LONG).show();
            if (guardado != null) {
                Intent abrir = new Intent(Intent.ACTION_VIEW).setDataAndType(guardado, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(abrir);
                } catch (ActivityNotFoundException e) {
                    // Sin app para abrirlo: queda en Descargas
                }
            }
        } catch (Exception e) {
            Log.e("Descarga", "No se ha podido guardar el fichero", e);
            Toast.makeText(getApplicationContext(), "No s'ha pogut descarregar el fitxer", Toast.LENGTH_LONG).show();
        }
    }

    private void protegerPantalla(boolean proteger) {
        if (proteger) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    private void configLoader() {
        Log.d("Config", "CCM - Config");
        mWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                if (consoleMessage.message().contains("Failed to execute 'postMessage'")) {
                    mWebView.loadUrl(URL + "/prMobileHome?tabAction=profile");
                } else {
                    //Log.d("MyApplication", consoleMessage.message() + " -- From line " + consoleMessage.lineNumber() + " of " + consoleMessage.sourceId());
                }
                return super.onConsoleMessage(consoleMessage);
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                // Si quedaba una seleccion a medias hay que cerrarla: el WebView no vuelve a
                // abrir el selector mientras tenga un callback sin responder.
                if (mUploadMessage != null) {
                    mUploadMessage.onReceiveValue(null);
                }
                mUploadMessage = filePathCallback;
                mFileChooserParams = fileChooserParams;
                openFileExplorer();
                return true;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                super.onGeolocationPermissionsShowPrompt(origin, callback);
                // Aquí otorgas el permiso para la geolocalización en el WebView
                Log.d("WebView", "CCM - onGeolocationPermissionsShowPrompt called for origin: " + origin);
                callback.invoke(origin, true, false);
            }
        });
        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return manejarUrl(request.getUrl());
            }

            // Android 5 y 6 (minSdk 21) solo llaman a esta version: sin ella, los tel:, mailto:
            // y whatsapp: no se abrian en esos moviles.
            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return manejarUrl(Uri.parse(url));
            }

            private boolean abrirFuera(Uri uri) {
                String host = uri.getHost();
                if (host == null) {
                    return false;
                }
                String ruta = uri.getPath() != null ? uri.getPath() : "";
                return host.equals("wa.me") || host.equals("api.whatsapp.com")
                        || host.equals("maps.google.com") || host.equals("maps.app.goo.gl")
                        || host.equals("goo.gl") && ruta.startsWith("/maps")
                        || host.endsWith("google.com") && ruta.startsWith("/maps")
                        || host.equals("calendar.google.com")
                        || host.equals("play.google.com") || host.equals("apps.apple.com");
            }

            private boolean manejarUrl(Uri uri) {
                String url = uri.toString();
                Log.i("UrlLoading", "url " + url);

                if (url.startsWith("https://accounts.google.com")) {
                    return false;
                } else if (abrirFuera(uri)) {
                    // WhatsApp, Maps, Calendar...: se abren en su app. Si se cargaban aqui el
                    // WebView se quedaba en una pagina en blanco o de la otra app.
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                        return true;
                    } catch (ActivityNotFoundException e) {
                        return false;
                    }
                } else if (url.startsWith("http:") || url.startsWith("https:")) {
                    return false;
                } else if (url.startsWith("intent:")) {
                    // Enlaces intent:// (Maps, apps de pago...): se abre la app y, si no esta
                    // instalada, la web alternativa que trae el enlace.
                    try {
                        Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                        intent.addCategory(Intent.CATEGORY_BROWSABLE);
                        intent.setComponent(null);
                        intent.setSelector(null);
                        try {
                            startActivity(intent);
                        } catch (ActivityNotFoundException e) {
                            String alternativa = intent.getStringExtra("browser_fallback_url");
                            if (alternativa != null) {
                                mWebView.loadUrl(alternativa);
                            }
                        }
                    } catch (Exception e) {
                        Log.e("WebView", "Enlace intent no valido: " + url, e);
                    }
                    return true;
                } else if (url.startsWith("whatsapp://")) {
                    // Se redirige a wa.me: funciona tenga o no WhatsApp instalado. Se conserva el
                    // telefono (whatsapp://send?phone=...&text=...): sin el, WhatsApp se abria sin
                    // destinatario, p. ej. en "contactar con el club".
                    String text = uri.getQueryParameter("text");
                    String phone = uri.getQueryParameter("phone");
                    String digitos = phone != null ? phone.replaceAll("[^0-9]", "") : "";
                    Uri wa = Uri.parse("https://wa.me/" + digitos
                            + (text != null ? "?text=" + Uri.encode(text) : ""));
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, wa));
                    } catch (Exception e) {
                        Toast.makeText(getApplicationContext(), "Unable to open WhatsApp share.", Toast.LENGTH_LONG).show();
                    }
                    return true;
                }

                // Otherwise allow the OS to handle things like tel, mailto, etc.
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    startActivity(intent);
                } catch (Exception e) {
                    Log.e("WebView", "Unexpected error occurred while handling URL: " + url, e);
                    Toast.makeText(MainActivity.this, "Unable to handle URL: " + url, Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // El servidor local usa un certificado de mkcert, que Android no reconoce. Solo
                // se acepta en debug y para *.localhost; en release se rechaza como siempre.
                String host = Uri.parse(error.getUrl()).getHost();
                if (BuildConfig.DEBUG && host != null && host.endsWith(".localhost")) {
                    handler.proceed();
                } else {
                    super.onReceivedSslError(view, handler, error);
                }
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                errorEnCarga = false;
                // Al cambiar de pagina el QR deja de verse aunque la web no llamara a stop()
                protegerPantalla(false);

                // Verifica si la URL no pertenece a tu dominio
                if (!esDominioPropio(url)) {
                    backButton.setVisibility(View.VISIBLE);
                    ocultarSplash();
                } else {
                    backButton.setVisibility(View.GONE);
                    mostrarSplash();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                ocultarSplash();
                paginaCargada = true;
                if (!errorEnCarga) {
                    ocultarSinConexion();
                }
                if (esDominioPropio(url)) {
                    view.evaluateJavascript(JS_ENGANCHE_QR, null);
                }

                if (locationTemporal != null) {
                    sendLocationToWebView(locationTemporal.getLatitude(), locationTemporal.getLongitude());
                }

                // Verifica si la URL no pertenece a tu dominio
                if (!esDominioPropio(url)) {
                    backButton.setVisibility(View.VISIBLE);
                } else {
                    backButton.setVisibility(View.GONE);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                // Solo ocultar el splash si el error es del frame principal (no de recursos embebidos)
                if (request.isForMainFrame()) {
                    Log.e("WebView", "Error cargando página principal: " + error.getErrorCode() + " " + error.getDescription());
                    ocultarSplash();
                    // Los enlaces con esquemas raros (-10) no son un problema de conexion
                    if (error.getErrorCode() != WebViewClient.ERROR_UNSUPPORTED_SCHEME) {
                        errorEnCarga = true;
                        urlFallida = request.getUrl().toString();
                        mostrarSinConexion();
                    }
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                super.onReceivedHttpError(view, request, errorResponse);
                if (request.isForMainFrame()) {
                    Log.e("WebView", "HTTP error en página principal: " + errorResponse.getStatusCode());
                    ocultarSplash();
                }
            }
        });

        // Timeout de seguridad: si en 30 segundos no carga, ocultar el splash
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!paginaCargada) {
                    Log.w("WebView", "Timeout: ocultando splash tras 30 segundos sin respuesta");
                    ocultarSplash();
                }
            }
        }, 30000);
    }

    // Una pagina es "de la app" si su host es el dominio de la app o un subdominio del mismo
    // dominio raiz: en Wiplay (webapp.wiplay.app) los clubes abren como bfcastellet.wiplay.app y
    // no deben mostrar el boton "Atras" de web externa. Antes se miraba url.contains(DOMAIN).
    private boolean esDominioPropio(String url) {
        String host = url != null ? Uri.parse(url).getHost() : null;
        if (host == null || DOMAIN == null) return false;
        String[] partes = DOMAIN.split("\\.");
        String raiz = partes.length >= 2
                ? partes[partes.length - 2] + "." + partes[partes.length - 1]
                : DOMAIN;
        return host.equals(raiz) || host.endsWith("." + raiz);
    }

    // Si el flavor usa un GIF como logo_splash (res/values/splash.xml) se anima con Glide y no
    // se muestra la barra de progreso; si no, el logo estatico con la barra como siempre.
    private boolean splashAnimado() {
        return getResources().getBoolean(R.bool.splash_animado);
    }

    private void prepararSinConexion() {
        sinConexion = findViewById(R.id.sinConexion);
        sinConexionTitulo = findViewById(R.id.sinConexionTitulo);
        sinConexionTexto = findViewById(R.id.sinConexionTexto);
        botonAjustes = findViewById(R.id.botonAjustes);
        Button reintentar = findViewById(R.id.botonReintentar);
        reintentar.setBackgroundTintList(ColorStateList.valueOf(
                Color.parseColor(getString(R.string.principal_color))));
        reintentar.setOnClickListener(v -> reintentarCarga());
        botonAjustes.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });

        // Si vuelve la conexion con la pantalla a la vista, se reintenta sola
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null) {
                avisoRed = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(@NonNull Network network) {
                        handler.post(() -> {
                            if (sinConexion.getVisibility() == View.VISIBLE) {
                                reintentarCarga();
                            }
                        });
                    }
                };
                try {
                    cm.registerDefaultNetworkCallback(avisoRed);
                } catch (RuntimeException e) {
                    Log.w("Red", "No se puede vigilar la conexion", e);
                    avisoRed = null;
                }
            }
        }
    }

    // Que ve el usuario segun el estado de la red: sin red, red bloqueada para la app (datos
    // moviles desactivados para ella) o red que hay pero no responde.
    @SuppressWarnings("deprecation")
    private void mostrarSinConexion() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo red = cm != null ? cm.getActiveNetworkInfo() : null;
        boolean bloqueada = red != null && red.getDetailedState() == NetworkInfo.DetailedState.BLOCKED;
        boolean sinRed = red == null || !red.isConnected();

        if (bloqueada) {
            sinConexionTitulo.setText(R.string.red_bloqueada_titulo);
            sinConexionTexto.setText(getString(R.string.red_bloqueada_texto, getString(R.string.app_name)));
        } else if (sinRed) {
            sinConexionTitulo.setText(R.string.sin_red_titulo);
            sinConexionTexto.setText(R.string.sin_red_texto);
        } else {
            sinConexionTitulo.setText(R.string.error_carga_titulo);
            sinConexionTexto.setText(R.string.error_carga_texto);
        }
        botonAjustes.setVisibility(bloqueada ? View.VISIBLE : View.GONE);
        sinConexion.setVisibility(View.VISIBLE);
        backButton.setVisibility(View.GONE);
    }

    private void ocultarSinConexion() {
        if (sinConexion != null) {
            sinConexion.setVisibility(View.GONE);
        }
    }

    private void reintentarCarga() {
        if (urlFallida != null) {
            mWebView.loadUrl(urlFallida);
        } else {
            mWebView.reload();
        }
    }

    private void mostrarSplash() {
        progressView.setVisibility(View.VISIBLE);
        cargando.setVisibility(View.VISIBLE);
        if (splashAnimado()) {
            progressBar.setVisibility(View.GONE);
            Glide.with(this)
                    .asGif()
                    .load(R.drawable.logo_splash)
                    .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                    .into(cargando);
        } else {
            progressBar.setVisibility(View.VISIBLE);
        }
    }

    private void ocultarSplash() {
        cargando.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        progressView.setVisibility(View.GONE);
        if (splashAnimado()) {
            Glide.with(this).clear(cargando);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent intent) {
        super.onActivityResult(requestCode, resultCode, intent);
        if (requestCode == FILECHOOSER_RESULTCODE) {
            if (null == mUploadMessage) return;
            // parseResult entiende tanto una seleccion simple (getData) como multiple (ClipData)
            mUploadMessage.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, intent));
            mUploadMessage = null;
            mFileChooserParams = null;
        }
    }

    // Antes se pedia READ_EXTERNAL_STORAGE y solo se abria el selector si se concedia. Desde
    // Android 13 ese permiso ya no existe para apps con target 33+: el sistema lo deniega sin
    // preguntar, el selector no se abria nunca y el callback se quedaba sin responder (el
    // modal de la foto de perfil se cerraba sin hacer nada). El selector del sistema no
    // necesita ningun permiso: devuelve un content:// al que ya tenemos acceso.
    private void openFileExplorer() {
        Intent i;
        if (mFileChooserParams != null) {
            // Respeta el accept="" y el multiple del <input type="file"> de la web
            i = mFileChooserParams.createIntent();
        } else {
            i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
        }
        try {
            startActivityForResult(Intent.createChooser(i, "Selecciona un archivo"), FILECHOOSER_RESULTCODE);
        } catch (ActivityNotFoundException e) {
            Log.e("FileChooser", "No hay ninguna app para elegir archivos", e);
            if (mUploadMessage != null) {
                mUploadMessage.onReceiveValue(null);
                mUploadMessage = null;
            }
            Toast.makeText(this, "No se ha encontrado ninguna app para elegir archivos", Toast.LENGTH_LONG).show();
        }
    }
}
