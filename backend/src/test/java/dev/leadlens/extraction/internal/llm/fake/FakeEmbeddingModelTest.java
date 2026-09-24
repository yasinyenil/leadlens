package dev.leadlens.extraction.internal.llm.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class FakeEmbeddingModelTest {

    private final FakeEmbeddingModel model = new FakeEmbeddingModel(768);

    @Test
    void embed_anyText_hasTheSchemaDimension() {
        assertThat(model.embed("Muster Logistik GmbH")).hasSize(768);
        assertThat(model.dimensions()).isEqualTo(768);
    }

    @Test
    void embed_sameText_isDeterministic() {
        assertThat(model.embed("Lagerhalle Krefeld")).isEqualTo(model.embed("Lagerhalle Krefeld"));
    }

    @Test
    void embed_differentText_yieldsDifferentVector() {
        assertThat(model.embed("Lagerhalle Krefeld")).isNotEqualTo(model.embed("Zahnlabor Köln"));
    }

    @Test
    void embed_anyText_isNormalisedSoCosineDistanceBehaves() {
        float[] vector = model.embed("Muster Logistik GmbH");

        double norm = 0;
        for (float value : vector) {
            norm += (double) value * value;
        }

        assertThat(Math.sqrt(norm)).isCloseTo(1.0, within(1e-6));
    }
}
