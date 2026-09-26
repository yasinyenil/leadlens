package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** S2-02: agencies are recognised by what they call themselves, and employers who deny it are not agencies. */
class StaffingAgencyDetectorTest {

    private final StaffingAgencyDetector detector = new StaffingAgencyDetector();

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "Rhein-Ruhr Personaldienstleistungen GmbH | Personaldienstleistungen",
                "PDL Personal-Dienstleistungen GmbH | Personal-Dienstleistungen",
                "Nord Zeitarbeit GmbH & Co. KG | Zeitarbeit",
                "ZAG Zeitarbeitsgesellschaft mbH | Zeitarbeitsgesellschaft",
                "Staplerfahrer (m/w/d) in Arbeitnehmerüberlassung | Arbeitnehmerüberlassung",
                "Lagerhelfer (m/w/d) - Arbeitnehmerueberlassung | Arbeitnehmerueberlassung",
                "Westfalen Personalservice GmbH | Personalservice",
                "Personal-Service Krefeld GmbH | Personal-Service",
                "Muster Personalvermittlung | Personalvermittlung",
                "Randstad Deutschland GmbH & Co. KG | Randstad",
                "Adecco Personaldienstleistungen GmbH | Personaldienstleistungen",
                "ManpowerGroup Deutschland GmbH | ManpowerGroup",
                "TEMPTON Personaldienstleistungen GmbH | Personaldienstleistungen",
                "Hays AG | Hays",
                "I.K. Hofmann GmbH | I.K. Hofmann",
                "Lagermitarbeiter (m/w/d) für Leiharbeit | Leiharbeit",
                "Warehouse staffing partner | staffing",
            })
    void match_agencyWording_isRecognised(String text, String expectedHit) {
        assertThat(detector.match(text)).contains(expectedHit);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Rheinlager Krefeld GmbH",
                "Ruhr Logistikzentrum GmbH & Co. KG",
                "Fachkraft für Lagerlogistik (m/w/d)",
                // denied, not confessed: these are employers hiring for themselves
                "Staplerfahrer (m/w/d) - keine Zeitarbeit",
                "Lagerhelfer (m/w/d) ohne Arbeitnehmerüberlassung",
                "Kommissionierer - keine klassische Zeitarbeit, Festanstellung",
                "Direct hire, no temporary staffing",
                // a word that merely contains an agency term or brand
                "Lagerzeitarbeiter Nord GmbH",
                "Hayssen Verpackungstechnik GmbH",
                "Randstadt Logistik",
                "Personalabteilung: Frau Muster",
            })
    void match_ordinaryEmployerOrDenial_isNotAnAgency(String text) {
        assertThat(detector.match(text)).isEmpty();
    }

    @Test
    void match_severalTexts_findsTheFirstHitInAnyOfThem() {
        assertThat(detector.match("Nord Logistik GmbH", null, "Staplerfahrer in Zeitarbeit"))
                .contains("Zeitarbeit");
    }

    @Test
    void quote_impressum_returnsTheLineThatSaysIt() {
        String impressum = """
                Impressum
                Nord Personal GmbH
                Hafenstraße 1, 47809 Krefeld
                Erlaubnis zur Arbeitnehmerüberlassung erteilt durch die Bundesagentur für Arbeit, Düsseldorf
                """;

        assertThat(detector.quote(impressum))
                .contains(
                        "Erlaubnis zur Arbeitnehmerüberlassung erteilt durch die Bundesagentur für Arbeit, Düsseldorf");
    }

    @Test
    void quote_textWithoutAgencyWording_isEmpty() {
        assertThat(detector.quote("Impressum\nRheinlager Krefeld GmbH\nHRB 12345"))
                .isEmpty();
    }
}
