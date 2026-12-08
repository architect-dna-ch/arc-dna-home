package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

/** 📋 Fixed writing rules for school texts (FR · EN · DE): structure, connectors, which tense when, register, checklist. */
final class WritingRules {
    private WritingRules() {}

    static final String FR = "🇫🇷 PRODUCTION ÉCRITE\n\n"
        + "1 · STRUKTUR\n"
        + "Einleitung (2–3 Sätze): Thema + was du sagen willst.\n"
        + "Hauptteil: 1 Absatz pro Punkt der Aufgabe → Aussage · Begründung · Beispiel.\n"
        + "Schluss: Fazit / deine Meinung, evtl. Ausblick.\n"
        + "Brief/Mail: « Madame, Monsieur, » … « Cordialement, » (formell) · « Salut Julie, » … « Bises » (informell)\n\n"
        + "2 · CONNECTEURS (mind. 4 verschiedene)\n"
        + "Anfang: d'abord, pour commencer, tout d'abord\n"
        + "Dazu: ensuite, de plus, en outre, par ailleurs\n"
        + "Gegensatz: cependant, pourtant, en revanche, par contre, mais\n"
        + "Grund/Folge: car, parce que, grâce à, à cause de, donc, c'est pourquoi, par conséquent\n"
        + "Beispiel: par exemple, notamment, en effet\n"
        + "Schluss: enfin, pour conclure, en conclusion, bref\n\n"
        + "3 · WELCHE ZEIT?\n"
        + "Passé composé = abgeschlossene Handlung (hier, l'an dernier, soudain) → j'ai mangé, je suis allé(e)\n"
        + "Imparfait = Beschreibung, Gewohnheit, lief gerade (quand j'étais petit, chaque jour) → je mangeais\n"
        + "Plus-que-parfait = noch früher → j'avais déjà mangé\n"
        + "Futur proche / simple: je vais partir · je partirai (demain, bientôt, à l'avenir)\n"
        + "Höflich: je voudrais, pourriez-vous …\n"
        + "Être-Verben (aller, venir, partir, rester …): Partizip angleichen → elle est allée\n\n"
        + "4 · CHECKLISTE VOR DER ABGABE\n"
        + "☐ Alle Punkte der Aufgabe drin?  ☐ Wörter gezählt?\n"
        + "☐ Absätze?  ☐ 4+ verschiedene connecteurs?\n"
        + "☐ Zeiten passen zu den Signalwörtern?\n"
        + "☐ Accords: Adjektive + Partizipien angeglichen?\n"
        + "☐ Gleicher Ton (vous / tu) bis zum Schluss?\n"
        + "☐ Letzte 5 Min: nur lesen + korrigieren, nichts Neues.";

    static final String EN = "🇬🇧 ENGLISH WRITING\n\n"
        + "1 · STRUCTURE\n"
        + "Introduction (2–3 sentences): topic + your aim.\n"
        + "Body: one paragraph per point of the task → point · reason · example.\n"
        + "Conclusion: sum up / your opinion.\n"
        + "Email: « Dear Mr Smith, » … « Kind regards, » (formal) · « Hi Tom, » … « Best, » (informal)\n\n"
        + "2 · LINKING WORDS (at least 4 different)\n"
        + "Start: firstly, to begin with\n"
        + "Add: moreover, furthermore, in addition, also\n"
        + "Contrast: however, on the other hand, nevertheless, although, but\n"
        + "Reason/result: because, since, due to, therefore, as a result, so\n"
        + "Example: for example, for instance, such as\n"
        + "End: finally, in conclusion, to sum up\n\n"
        + "3 · WHICH TENSE?\n"
        + "Past simple = finished time (yesterday, in 2019, ago, last week) → I went\n"
        + "Present perfect = up to now / no time given (since, for, ever, never, already, yet, just) → I have been\n"
        + "Past continuous = in progress when something happened → I was doing my homework when you phoned\n"
        + "Past perfect = earlier past (before, after, already … when) → they had finished / after finishing\n"
        + "Present perfect continuous = since/for + still going → I have been learning for 2 hours\n"
        + "Future: will (decide now, predict) · going to (plan) · present continuous (fixed arrangement)\n\n"
        + "4 · CHECKLIST BEFORE YOU HAND IN\n"
        + "☐ Every point of the task?  ☐ Word count?\n"
        + "☐ Paragraphs?  ☐ 4+ different linking words?\n"
        + "☐ Tense matches the signal words?\n"
        + "☐ He/she/it → -s (she works)?  ☐ No contractions in formal texts?\n"
        + "☐ Same tone (formal / informal) to the end?\n"
        + "☐ Last 5 min: only read and fix, nothing new.";

    static final String DE = "🇩🇪 DEUTSCHER TEXT\n\n"
        + "1 · AUFBAU\n"
        + "Einleitung: Anlass / Thema + These.\n"
        + "Hauptteil: pro Argument ein Absatz → Behauptung · Begründung · Beispiel.\n"
        + "Schluss: Fazit, eigene Meinung, evtl. Ausblick oder Forderung.\n"
        + "Brief: « Sehr geehrte Frau …, » … « Freundliche Grüsse » (formell)\n\n"
        + "2 · VERBINDUNGSWÖRTER (mind. 4 verschiedene)\n"
        + "Anfang: zunächst, zuerst, einerseits\n"
        + "Dazu: ausserdem, zudem, darüber hinaus, auch\n"
        + "Gegensatz: jedoch, allerdings, hingegen, andererseits, trotzdem\n"
        + "Grund/Folge: weil, da, denn, deshalb, daher, folglich\n"
        + "Beispiel: zum Beispiel, beispielsweise, etwa\n"
        + "Schluss: schliesslich, zusammenfassend, abschliessend\n\n"
        + "3 · ZEITFORMEN\n"
        + "Präteritum beim schriftlichen Erzählen (ich ging, sie sagte).\n"
        + "Präsens für Argumente und Meinungen.\n"
        + "Plusquamperfekt für 'noch früher' (nachdem ich gegessen hatte).\n"
        + "Höflich: Konjunktiv II (ich würde, ich hätte gerne, könnten Sie).\n\n"
        + "4 · CHECKLISTE VOR DER ABGABE\n"
        + "☐ Alle Teile der Aufgabe?  ☐ Wörter gezählt?\n"
        + "☐ Absätze?  ☐ 4+ verschiedene Verbindungswörter?\n"
        + "☐ Kommas vor weil, dass, obwohl, die/der (Nebensatz)?\n"
        + "☐ Verb an 2. Stelle im Hauptsatz, am Ende im Nebensatz?\n"
        + "☐ « ss » statt « ß » (Schweiz)?\n"
        + "☐ Letzte 5 Min: nur lesen und korrigieren.";

    static void show(Activity a, Consumer<CharSequence> toBoard) {
        String[] langs = {"🇫🇷 Français", "🇬🇧 English", "🇩🇪 Deutsch"};
        new AlertDialog.Builder(a).setTitle(L.t("📋 Schreib-Regeln")).setItems(langs, (d, i) -> {
            String text = i == 0 ? FR : i == 1 ? EN : DE;
            float dpx = a.getResources().getDisplayMetrics().density;
            TextView t = new TextView(a);
            t.setText(text);
            t.setTextSize(15);
            t.setLineSpacing(0, 1.25f);
            t.setTextIsSelectable(true);
            t.setPadding((int) (22 * dpx), (int) (12 * dpx), (int) (22 * dpx), (int) (8 * dpx));
            ScrollView sv = new ScrollView(a);
            sv.addView(t);
            new AlertDialog.Builder(a).setView(sv)
                .setPositiveButton(L.t("AUFS BOARD"), (dd, w) -> toBoard.accept(text))
                .setNegativeButton("OK", null)
                .show();
        }).show();
    }
}
