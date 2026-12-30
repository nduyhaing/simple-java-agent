package com.simplejavaagent.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.model.Provider.Kind;
import com.simplejavaagent.model.ProviderController.ProviderRequest;
import org.junit.jupiter.api.Test;

class ProviderControllerTest {

    private static final String ADDRESS = "https://api.example.com/v1";

    private final ProviderRepository providers = mock();
    private final ProviderController controller = new ProviderController(providers);
    private final Provider stored = new Provider(UUID.randomUUID(), "Old", Kind.OPENAI, ADDRESS, "secret");

    @Test
    void keepsTheKeyWhenOnlyTheNameChanges() {
        given(providers.find(stored.id())).willReturn(Optional.of(stored));

        var view = controller.update(stored.id(), new ProviderRequest("New", Kind.OPENAI, ADDRESS, null));

        assertThat(view.hasApiKey()).isTrue();
        verify(providers).save(new Provider(stored.id(), "New", Kind.OPENAI, ADDRESS, "secret"));
    }

    @Test
    void neverSendsTheKeyToANewAddress() {
        given(providers.find(stored.id())).willReturn(Optional.of(stored));
        ProviderRequest request = new ProviderRequest("Old", Kind.OPENAI, "https://other.example.com/v1", null);

        assertThatThrownBy(() -> controller.update(stored.id(), request)).hasMessageContaining("API key");
    }
}
