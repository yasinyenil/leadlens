package dev.leadlens.extraction.rules;

import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Phone numbers in E.164 (docs/09 §1). libphonenumber does the finding as well as the formatting: German pages write
 * numbers in half a dozen styles, and a regex of our own would either miss half of them or match postal codes.
 */
final class PhoneRule {

    private static final PhoneNumberUtil PHONES = PhoneNumberUtil.getInstance();

    private PhoneRule() {}

    static List<String> findIn(String text) {
        LinkedHashSet<String> numbers = new LinkedHashSet<>();
        for (var match : PHONES.findNumbers(text, "DE")) {
            if (PHONES.isValidNumber(match.number())) {
                numbers.add(PHONES.format(match.number(), PhoneNumberFormat.E164));
            }
        }
        return List.copyOf(numbers);
    }
}
