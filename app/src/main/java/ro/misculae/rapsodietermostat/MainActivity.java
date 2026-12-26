package ro.misculae.rapsodietermostat;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String BROKER = "ssl://sdd61a0a.aka.eu-central-1.emqxsl.com:8883";
    private static final String USER = "misculae_esp32";
    private static final String SENSOR = "misculae/termostat/senzor";
    private static final String COMMAND = "misculae/termostat/comanda";
    private static final String STATE_TOPIC = "misculae/termostat/stare";
    private static final String PREFS = "rapsodie_settings";

    private final int BG = Color.rgb(16, 24, 32);
    private final int CARD = Color.rgb(27, 39, 50);
    private final int ORANGE = Color.rgb(255, 159, 67);
    private final int GREEN = Color.rgb(85, 194, 163);
    private final int MUTED = Color.rgb(154, 167, 178);
    private final int WHITE = Color.WHITE;

    private MqttAsyncClient mqtt;
    private TextView temperature, humidity, relay, modeValue, sensorValue, connection, flame;
    private TextView dayValue, nightValue, manualValue, hysteresisValue;
    private Button autoButton, manualButton;
    private String mode = "auto";
    private double day = 23.0, night = 25.0, manual = 22.0, hysteresis = 0.5;
    private JSONObject pending;
    private boolean dirty = false;
    private boolean connecting = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        loadSettings();
        buildScreen();

        String password = SecretStore.load(this);
        if (password == null || password.isEmpty()) {
            askPassword();
        } else {
            connect(password);
        }
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        scroll.addView(root);

        TextView eyebrow = text("TERMOSTAT INTELIGENT", 12, MUTED, true);
        eyebrow.setLetterSpacing(0.12f);
        root.addView(eyebrow);

        TextView title = text("Rapsodie", 30, WHITE, true);
        root.addView(title);
        TextView subtitle = text("Termostat Google", 15, MUTED, false);
        root.addView(subtitle);

        LinearLayout tempCard = card();
        tempCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        TextView tempLabel = text("TEMPERATURA CAMEREI", 12, MUTED, true);
        tempCard.addView(tempLabel);
        temperature = text("--.-- °C", 42, WHITE, true);
        tempCard.addView(temperature);
        humidity = text("Umiditate: -- %", 14, MUTED, false);
        tempCard.addView(humidity);
        root.addView(tempCard, params(0, -2, 0, 20, 0, 16));

        LinearLayout controlCard = card();
        controlCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        controlCard.addView(text("CONTROL ÎNCĂLZIRE", 14, WHITE, true));

        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        autoButton = button("AUTO", ORANGE);
        manualButton = button("MANUAL", MUTED);
        modes.addView(autoButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        modes.addView(manualButton, new LinearLayout.LayoutParams(0, dp(46), 1));
        controlCard.addView(modes, params(0, -2, 0, 12, 0, 12));

        autoButton.setOnClickListener(v -> {
            mode = "auto";
            dirty = true;
            saveSettings();
            refreshControls();
            publishSettings();
        });
        manualButton.setOnClickListener(v -> {
            mode = "manual";
            dirty = true;
            saveSettings();
            refreshControls();
            publishSettings();
        });

        LinearLayout autoPanel = new LinearLayout(this);
        autoPanel.setOrientation(LinearLayout.VERTICAL);
        autoPanel.setTag("autoPanel");
        controlCard.addView(autoPanel);

        LinearLayout dayRow = settingRow("ZI · 08:00–18:30");
        dayValue = (TextView) dayRow.getTag();
        addStepper(dayRow, "zi");
        autoPanel.addView(dayRow);

        LinearLayout nightRow = settingRow("NOAPTE · 18:30–08:00");
        nightValue = (TextView) nightRow.getTag();
        addStepper(nightRow, "noapte");
        autoPanel.addView(nightRow);

        LinearLayout manualPanel = new LinearLayout(this);
        manualPanel.setOrientation(LinearLayout.VERTICAL);
        manualPanel.setTag("manualPanel");
        controlCard.addView(manualPanel);

        LinearLayout manualRow = settingRow("TEMPERATURĂ MANUALĂ");
        manualValue = (TextView) manualRow.getTag();
        addStepper(manualRow, "manual");
        manualPanel.addView(manualRow);

        LinearLayout hysteresisRow = settingRow("HISTEREZIS");
        hysteresisValue = (TextView) hysteresisRow.getTag();
        addHysteresisStepper(hysteresisRow);
        controlCard.addView(hysteresisRow, params(0, -2, 0, 10, 0, 0));

        Button send = button("TRIMITE SETĂRILE LA ESP32", ORANGE);
        send.setTextColor(BG);
        send.setOnClickListener(v -> publishSettings());
        controlCard.addView(send, params(0, dp(48), 0, 14, 0, 0));

        root.addView(controlCard, params(0, -2, 0, 0, 0, 16));

        LinearLayout statusCard = card();
        statusCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        statusCard.addView(text("STARE SISTEM", 14, WHITE, true));

        flame = text("♨️  ÎNCĂLZIRE OPRITĂ", 17, MUTED, true);
        statusCard.addView(flame, params(0, -2, 0, 12, 0, 12));

        relay = text("Releu: --", 14, WHITE, false);
        modeValue = text("Mod ESP32: --", 14, MUTED, false);
        sensorValue = text("Senzor: --", 14, MUTED, false);
        statusCard.addView(relay);
        statusCard.addView(modeValue, params(0, -2, 0, 6, 0, 0));
        statusCard.addView(sensorValue, params(0, -2, 0, 6, 0, 0));

        connection = text("Se inițializează...", 13, MUTED, false);
        statusCard.addView(connection, params(0, -2, 0, 14, 0, 0));
        Button reconnect = button("CONFIGURARE CONEXIUNE", GREEN);
        reconnect.setOnClickListener(v -> askPassword());
        statusCard.addView(reconnect, params(0, dp(44), 0, 12, 0, 0));

        root.addView(statusCard);
        setContentView(scroll);
        refreshControls();
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(18));
        box.setBackground(bg);
        return box;
    }

    private LinearLayout settingRow(String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        TextView heading = text(label, 12, MUTED, true);
        row.addView(heading);

        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView value = text("-- °C", 22, WHITE, true);
        line.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(line);
        row.setTag(value);
        return row;
    }

    private void addStepper(LinearLayout row, String key) {
        LinearLayout line = (LinearLayout) row.getChildAt(1);
        Button minus = button("−", MUTED);
        Button plus = button("+", ORANGE);
        minus.setTextSize(22);
        plus.setTextSize(22);
        line.addView(minus, params(dp(48), dp(42), 0, 0, 0, 0));
        line.addView(plus, params(dp(48), dp(42), 8, 0, 0, 0));

        minus.setOnClickListener(v -> changeTemp(key, -0.5));
        plus.setOnClickListener(v -> changeTemp(key, 0.5));
    }

    private void addHysteresisStepper(LinearLayout row) {\n        LinearLayout line = (LinearLayout) row.getChildAt(1);\n        Button minus = button("−", MUTED);\n        Button plus = button("+", ORANGE);\n        minus.setTextSize(22);\n        plus.setTextSize(22);\n        line.addView(minus, params(dp(48), dp(42), 0, 0, 0, 0));\n        line.addView(plus, params(dp(48), dp(42), 8, 0, 0, 0));\n        minus.setOnClickListener(v -> changeHysteresis(-0.1));\n        plus.setOnClickListener(v -> changeHysteresis(0.1));\n    }\n\n    private void changeHysteresis(double delta) {\n        hysteresis = Math.max(0.1, Math.min(2.0, Math.round((hysteresis + delta) * 10.0) / 10.0));\n        dirty = true;\n        saveSettings();\n        refreshControls();\n    }\n\n    private void changeTemp(String key, double delta) {
        double value = getValue(key) + delta;
        value = Math.max(5.0, Math.min(30.0, value));
        setValue(key, Math.round(value * 10.0) / 10.0);
        dirty = true;
        saveSettings();
        refreshControls();
    }

    private double getValue(String key) {
        if ("zi".equals(key)) return day;
        if ("noapte".equals(key)) return night;
        return manual;
    }

    private void setValue(String key, double value) {
        if ("zi".equals(key)) day = value;
        else if ("noapte".equals(key)) night = value;
        else manual = value;
    }

    private void refreshControls() {
        dayValue.setText(String.format(Locale.getDefault(), "%.1f °C", day));
        nightValue.setText(String.format(Locale.getDefault(), "%.1f °C", night));
        manualValue.setText(String.format(Locale.getDefault(), "%.1f °C", manual));\n        hysteresisValue.setText(String.format(Locale.getDefault(), "%.1f °C", hysteresis));
        autoButton.setBackground(round(mode.equals("auto") ? ORANGE : BG));
        manualButton.setBackground(round(mode.equals("manual") ? ORANGE : BG));
        autoButton.setTextColor(mode.equals("auto") ? BG : WHITE);
        manualButton.setTextColor(mode.equals("manual") ? BG : WHITE);

        LinearLayout control = (LinearLayout) autoButton.getParent().getParent();
        LinearLayout autoPanel = (LinearLayout) control.findViewWithTag("autoPanel");
        LinearLayout manualPanel = (LinearLayout) control.findViewWithTag("manualPanel");
        if (autoPanel != null) autoPanel.setVisibility(mode.equals("auto") ? View.VISIBLE : View.GONE);
        if (manualPanel != null) manualPanel.setVisibility(mode.equals("manual") ? View.VISIBLE : View.GONE);
    }

    private GradientDrawable round(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(12));
        return drawable;
    }

    private Button button(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setAllCaps(false);
        b.setTextColor(WHITE);
        b.setBackground(round(color));
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void loadSettings() {
        android.content.SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        mode = p.getString("mod", "auto");
        day = Double.longBitsToDouble(p.getLong("zi", Double.doubleToLongBits(23.0)));
        night = Double.longBitsToDouble(p.getLong("noapte", Double.doubleToLongBits(25.0)));
        manual = Double.longBitsToDouble(p.getLong("manual", Double.doubleToLongBits(22.0)));\n        hysteresis = Double.longBitsToDouble(p.getLong("histerezis", Double.doubleToLongBits(0.5)));
    }

    private void saveSettings() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("mod", mode)
                .putLong("zi", Double.doubleToLongBits(day))
                .putLong("noapte", Double.doubleToLongBits(night))
                .putLong("manual", Double.doubleToLongBits(manual))\n                .putLong("histerezis", Double.doubleToLongBits(hysteresis))
                .apply();
    }

    private JSONObject settingsJson() {
        JSONObject data = new JSONObject();
        try {
            data.put("mod", mode);
            data.put("zi", day);
            data.put("noapte", night);
            data.put("manual", manual);\n            data.put("histerezis", hysteresis);
        } catch (Exception ignored) {}
        return data;
    }

    private void publishSettings() {
        if (mqtt == null || !mqtt.isConnected()) {
            setStatus("Setări salvate · MQTT neconectat", false);
            return;
        }

        pending = settingsJson();
        dirty = true;

        try {
            MqttMessage message = new MqttMessage(pending.toString().getBytes(StandardCharsets.UTF_8));
            message.setQos(1);
            message.setRetained(false);
            mqtt.publish(COMMAND, message, null, new IMqttActionListener() {
                @Override public void onSuccess(org.eclipse.paho.client.mqttv3.IMqttToken token) {
                    setStatus("Comandă trimisă · aștept confirmarea ESP32...", true);
                }
                @Override public void onFailure(org.eclipse.paho.client.mqttv3.IMqttToken token, Throwable error) {
                    setStatus("Trimiterea comenzii a eșuat", false);
                }
            });
        } catch (MqttException e) {
            setStatus("Eroare MQTT la trimiterea setărilor", false);
        }
    }

    private void connect(String password) {
        if (connecting) return;
        connecting = true;
        setStatus("Se conectează la EMQX...", false);

        try {
            String clientId = "Rapsodie-" + UUID.randomUUID().toString().substring(0, 8);
            mqtt = new MqttAsyncClient(BROKER, clientId, new MemoryPersistence());

            mqtt.setCallback(new MqttCallbackExtended() {
                @Override public void connectComplete(boolean reconnect, String serverURI) {
                    runOnUiThread(() -> {
                        setStatus("Conectată · date live", true);
                        subscribeTopics();
                        if (pending != null) publishSettings();
                    });
                }

                @Override public void connectionLost(Throwable cause) {
                    runOnUiThread(() -> setStatus("Conexiune pierdută · reconectare...", false));
                }

                @Override public void messageArrived(String topic, MqttMessage message) {
                    String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                    runOnUiThread(() -> handleMessage(topic, payload));
                }

                @Override public void deliveryComplete(IMqttDeliveryToken token) {}
            });

            MqttConnectOptions options = new MqttConnectOptions();
            options.setUserName(USER);
            options.setPassword(password.toCharArray());
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setKeepAliveInterval(30);
            options.setConnectionTimeout(15);

            mqtt.connect(options, null, new IMqttActionListener() {
                @Override public void onSuccess(org.eclipse.paho.client.mqttv3.IMqttToken token) {
                    connecting = false;
                }

                @Override public void onFailure(org.eclipse.paho.client.mqttv3.IMqttToken token, Throwable error) {
                    connecting = false;
                    runOnUiThread(() -> setStatus("Conectare eșuată · verifică parola și internetul", false));
                }
            });
        } catch (Exception e) {
            connecting = false;
            setStatus("Nu s-a putut inițializa conexiunea MQTT", false);
        }
    }

    private void subscribeTopics() {
        if (mqtt == null || !mqtt.isConnected()) return;
        try {
            mqtt.subscribe(SENSOR, 0);
            mqtt.subscribe(STATE_TOPIC, 0);
        } catch (MqttException e) {
            setStatus("Eroare la abonarea la topicuri", false);
        }
    }

    private void handleMessage(String topic, String payload) {
        try {
            JSONObject data = new JSONObject(payload);

            if (SENSOR.equals(topic)) {
                if (data.has("temperatura")) {
                    temperature.setText(String.format(Locale.getDefault(), "%.2f °C", data.optDouble("temperatura")));
                }
                if (data.has("umiditate")) {
                    humidity.setText(String.format(Locale.getDefault(), "Umiditate: %.1f %%", data.optDouble("umiditate")));
                }
                return;
            }

            if (!STATE_TOPIC.equals(topic)) return;

            if (data.has("temperatura") && data.optDouble("temperatura") != 0) {
                temperature.setText(String.format(Locale.getDefault(), "%.2f °C", data.optDouble("temperatura")));
            }
            if (data.has("umiditate") && data.optDouble("umiditate") != 0) {
                humidity.setText(String.format(Locale.getDefault(), "Umiditate: %.1f %%", data.optDouble("umiditate")));
            }

            String relayState = data.optString("releu", "OPRIT");
            boolean isOn = "PORNIT".equalsIgnoreCase(relayState)
                    || "ON".equalsIgnoreCase(relayState)
                    || Boolean.TRUE.equals(data.opt("releu"));

            relay.setText("Releu: " + (isOn ? "PORNIT" : "OPRIT"));
            relay.setTextColor(isOn ? ORANGE : WHITE);
            flame.setText(isOn ? "🔥  CENTRALA FUNCȚIONEAZĂ" : "♨️  ÎNCĂLZIRE OPRITĂ");
            flame.setTextColor(isOn ? ORANGE : MUTED);

            if (data.has("mod")) modeValue.setText("Mod ESP32: " + data.optString("mod").toUpperCase(Locale.ROOT));
            if (data.has("senzor_ok")) {
                sensorValue.setText("Senzor: " + (data.optBoolean("senzor_ok") ? "ONLINE" : "OFFLINE"));
            }

            if (pending != null && matches(data, pending)) {
                pending = null;
                dirty = false;
                mode = data.optString("mod", mode).toLowerCase(Locale.ROOT);
                day = data.optDouble("zi", day);
                night = data.optDouble("noapte", night);
                manual = data.optDouble("manual", manual);
                saveSettings();
                refreshControls();
                setStatus("Setări confirmate de ESP32!", true);
            } else if (!dirty && pending == null) {
                if (data.has("mod")) mode = data.optString("mod").toLowerCase(Locale.ROOT);
                if (data.has("zi")) day = data.optDouble("zi");
                if (data.has("noapte")) night = data.optDouble("noapte");
                if (data.has("manual")) manual = data.optDouble("manual");
                saveSettings();
                refreshControls();
            }
        } catch (Exception e) {
            setStatus("Mesaj MQTT invalid", false);
        }
    }

    private boolean matches(JSONObject received, JSONObject expected) {
        String receivedMode = received.optString("mod", "").toLowerCase(Locale.ROOT);
        if (!receivedMode.equals(expected.optString("mod", ""))) return false;

        String[] keys = {"zi", "noapte", "manual", "histerezis"};
        for (String key : keys) {
            if (!received.has(key)) return false;
            if (Math.abs(received.optDouble(key, -999) - expected.optDouble(key, -998)) >= 0.05) {
                return false;
            }
        }
        return true;
    }

    private void setStatus(String value, boolean ok) {
        if (connection == null) return;
        connection.setText(value);
        connection.setTextColor(ok ? GREEN : MUTED);
    }

    private void askPassword() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Parola MQTT");

        new AlertDialog.Builder(this)
                .setTitle("Conectare la termostat")
                .setMessage("Introdu parola contului MQTT pentru brokerul EMQX.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("Conectare", (dialog, which) -> {
                    String password = input.getText().toString().trim();
                    if (password.isEmpty()) {
                        askPassword();
                        return;
                    }
                    try {
                        SecretStore.save(this, password);
                        connect(password);
                    } catch (Exception e) {
                        setStatus("Nu am putut salva parola în siguranță", false);
                    }
                })
                .setNegativeButton("Mai târziu", (dialog, which) -> setStatus("Neconectată", false))
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mqtt != null) {
            try { mqtt.disconnectForcibly(0, 0, false); } catch (Exception ignored) {}
            try { mqtt.close(); } catch (Exception ignored) {}
        }
    }
}
