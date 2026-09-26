package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrganizationResolverTest {

    @ParameterizedTest
    @ValueSource(strings = {"+498001234567", "+4918061234567", "+4990012345678", "+491371234567", "+491381234567"})
    void isHotline_serviceNumbers_areNotEvidenceOfTheSameCompany(String phone) {
        assertThat(OrganizationResolver.isHotline(phone)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"+492151555123", "+4920344556677", "+4917612345678", "+498912345678"})
    void isHotline_geographicAndMobileNumbers_areNot(String phone) {
        assertThat(OrganizationResolver.isHotline(phone)).isFalse();
    }
}
