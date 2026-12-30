package com.simplejavaagent.model;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.model.Provider.Kind;
import com.simplejavaagent.web.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/providers")
class ProviderController {

    /** What the browser gets: never the key, only whether there is one. */
    record ProviderView(UUID id, String name, Kind kind, String baseUrl, boolean hasApiKey) {

        static ProviderView of(Provider provider) {
            return new ProviderView(provider.id(), provider.name(), provider.kind(), provider.baseUrl(),
                    provider.apiKey() != null);
        }
    }

    /** @param apiKey may be left out when changing a provider at the same address, which keeps the current one */
    record ProviderRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull Kind kind,
            @NotNull @Size(max = 500) @Pattern(regexp = "https?://\\S+", message = "must be a web address") String baseUrl,
            @Size(max = 1000) String apiKey) {
    }

    private final ProviderRepository providers;

    ProviderController(ProviderRepository providers) {
        this.providers = providers;
    }

    @GetMapping
    List<ProviderView> list() {
        return providers.findAll().stream().map(ProviderView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProviderView create(@Valid @RequestBody ProviderRequest request) {
        return save(UUID.randomUUID(), request, null);
    }

    @PutMapping("/{id}")
    ProviderView update(@PathVariable UUID id, @Valid @RequestBody ProviderRequest request) {
        Provider current = providers.find(id).orElseThrow(() -> new NotFoundException("Provider not found"));
        // A stored key is only ever sent to the address it was entered for.
        return save(id, request, current.baseUrl().equals(request.baseUrl()) ? current.apiKey() : null);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        if (!providers.delete(id)) {
            throw new NotFoundException("Provider not found");
        }
    }

    private ProviderView save(UUID id, ProviderRequest request, String currentKey) {
        String key = request.apiKey() == null || request.apiKey().isBlank() ? currentKey : request.apiKey().strip();
        if (key == null && request.kind() != Kind.OLLAMA) {
            throw new IllegalArgumentException("This provider needs an API key");
        }
        Provider provider = new Provider(id, request.name().strip(), request.kind(), request.baseUrl(), key);
        providers.save(provider);
        return ProviderView.of(provider);
    }
}
