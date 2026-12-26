package com.neelastack.wellness;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class BrowserPush {
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String publicKey,contact;
    private final PrivateKey key;
    private final JsonMapper json=new JsonMapper();

    BrowserPush(@Value("${PUSH_PUBLIC_KEY:}") String pub,@Value("${PUSH_PRIVATE_KEY:}") String secret,
                @Value("${PUSH_CONTACT:}") String contact) throws GeneralSecurityException {
        this.publicKey=pub;
        this.contact=contact;
        if(pub.isBlank() && secret.isBlank() && contact.isBlank()){key=null;return;}
        if(!contact.matches("mailto:[^\\s@]+@[^\\s@]+"))throw new IllegalArgumentException("Set PUSH_CONTACT to a mailto address");
        KeyFactory factory=KeyFactory.getInstance("EC");
        key=factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(secret)));
        byte[] raw=Base64.getUrlDecoder().decode(pub);
        if(raw.length!=65||raw[0]!=4)throw new InvalidKeyException("Expected uncompressed P-256 public key");
        var params=AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        var point=new ECPoint(new java.math.BigInteger(1,raw,1,32),new java.math.BigInteger(1,raw,33,32));
        var publicEC=factory.generatePublic(new ECPublicKeySpec(point,params.getParameterSpec(ECParameterSpec.class)));
        var check=Signature.getInstance("SHA256withECDSA");
        check.initSign(key);check.update(raw);byte[] signed=check.sign();
        check.initVerify(publicEC);check.update(raw);
        if(!check.verify(signed))throw new InvalidKeyException("Push keys do not match");
    }
    String publicKey(){return publicKey;}
    static boolean allowed(String url){
        if(url==null||url.length()>2048)return false;
        try{
            URI u=URI.create(url);
            return "https".equals(u.getScheme()) && u.getHost()!=null && u.getHost().equals(u.getRawAuthority())
              && Set.of("fcm.googleapis.com","updates.push.services.mozilla.com","web.push.apple.com").contains(u.getHost())
              && u.getRawPath().matches("/[a-zA-Z0-9_/:.~-]{8,}") && !u.getRawPath().contains("..")
              && u.getRawQuery()==null && u.getRawFragment()==null;
        }catch(IllegalArgumentException ignored){return false;}
    }
    private String encode(byte[] bytes){return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
    HttpRequest request(String endpoint,int ttl) throws GeneralSecurityException {
        if(key==null||!allowed(endpoint))throw new IllegalArgumentException();
        URI uri=URI.create(endpoint);
        var header=encode(json.writeValueAsBytes(Map.of("typ","JWT","alg","ES256")));
        var claims=encode(json.writeValueAsBytes(Map.of("aud","https://"+uri.getHost(),"sub",contact,
                "exp",Instant.now().plusSeconds(3600).getEpochSecond())));
        String input=header+"."+claims;
        Signature signature=Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(key);signature.update(input.getBytes(StandardCharsets.US_ASCII));
        String token=input+"."+encode(signature.sign());
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
          .header("Authorization","vapid t="+token+", k="+publicKey).header("TTL",Integer.toString(ttl))
          .POST(HttpRequest.BodyPublishers.noBody()).build();
    }
    int deliver(String endpoint,int ttl) throws Exception {
        return client.send(request(endpoint,ttl),HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
