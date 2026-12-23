package com.cainanbt.softwares.controleja.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserLoginDTO {
    @NotBlank(message = "O email é obrigatório")
    @Size(max = 254, message = "O email deve ter até 254 caracteres")
    private String email;
    @NotBlank(message = "A senha é obrigatória")
    private String password;
    private String refreshToken;
}