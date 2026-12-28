package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.repositories.PushRepository;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/controle_ja_api/v1/push")
public class PushController {
    private final PushRepository repository;

    public PushController(PushRepository repository) {
        this.repository = repository;
    }

    // toString sobrescrito para o token nunca ir a log.
    public record RegisterToken(@NotBlank @Size(max = 512) String token,
                                @NotNull @Pattern(regexp = "android") String platform) {
        @Override
        public String toString() {
            return "RegisterToken[platform=" + platform + "]";
        }
    }

    public record RemoveToken(@NotBlank @Size(max = 512) String token) {
        @Override
        public String toString() {
            return "RemoveToken[]";
        }
    }

    public record UpdatePreferences(@NotNull Boolean promotions, @NotNull Boolean supportReplies) {}

    @PostMapping("/tokens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void register(@Valid @RequestBody RegisterToken request) {
        repository.saveToken(currentUser(), request.token(), request.platform());
    }

    @DeleteMapping("/tokens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@Valid @RequestBody RemoveToken request) {
        repository.deleteToken(currentUser(), request.token());
    }

    @GetMapping("/preferences")
    public PushRepository.Preferences preferences() {
        return repository.preferences(currentUser());
    }

    @PutMapping("/preferences")
    public PushRepository.Preferences update(@Valid @RequestBody UpdatePreferences request) {
        var preferences = new PushRepository.Preferences(request.promotions(), request.supportReplies());
        repository.savePreferences(currentUser(), preferences);
        return preferences;
    }

    private static UUID currentUser() {
        return SecurityContextUtils.getCurrentUser().getId();
    }
}
