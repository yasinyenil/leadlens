package dev.leadlens.collection.internal;

import java.util.Map;
import java.util.Optional;

/**
 * The Bundesländer by ISO 3166-2 code, as the search APIs want them: by name (Jobsuche's "wo", the text of a Places
 * query). Shared by the connectors that search by place name.
 */
public final class GermanStates {

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("DE-BW", "Baden-Württemberg"),
            Map.entry("DE-BY", "Bayern"),
            Map.entry("DE-BE", "Berlin"),
            Map.entry("DE-BB", "Brandenburg"),
            Map.entry("DE-HB", "Bremen"),
            Map.entry("DE-HH", "Hamburg"),
            Map.entry("DE-HE", "Hessen"),
            Map.entry("DE-MV", "Mecklenburg-Vorpommern"),
            Map.entry("DE-NI", "Niedersachsen"),
            Map.entry("DE-NW", "Nordrhein-Westfalen"),
            Map.entry("DE-RP", "Rheinland-Pfalz"),
            Map.entry("DE-SL", "Saarland"),
            Map.entry("DE-SN", "Sachsen"),
            Map.entry("DE-ST", "Sachsen-Anhalt"),
            Map.entry("DE-SH", "Schleswig-Holstein"),
            Map.entry("DE-TH", "Thüringen"));

    private GermanStates() {}

    public static Optional<String> name(String isoCode) {
        return Optional.ofNullable(NAMES.get(isoCode));
    }
}
