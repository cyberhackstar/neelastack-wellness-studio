package com.neelastack.wellness;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
        @NotNull @Pattern(regexp = "challenge|interest") String kind,
        @NotBlank @Size(max = 80) String offer,
        @Size(max = 20) String batch,
        @NotBlank @Size(max = 80) String name,
        @NotNull @Pattern(regexp = "\\+[1-9][0-9 ]{7,16}") String phone,
        @Email @Size(max = 160) String email,
        @AssertTrue boolean consent,Boolean followup,String source,String campaign) {
    public RegistrationRequest(String kind,String offer,String batch,String name,String phone,String email,boolean consent,Boolean followup){
        this(kind,offer,batch,name,phone,email,consent,followup,null,null);
    }
    public RegistrationRequest(String kind,String offer,String batch,String name,String phone,String email,boolean consent){
        this(kind,offer,batch,name,phone,email,consent,false);
    }
}
