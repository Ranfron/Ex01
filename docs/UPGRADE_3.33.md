# ExplorerPro 3.33.0: vault ki key ab Argon2id se

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein,
khaaskar `VaultTest`, `VaultArgon2Test` aur `VaultBoxTest`.

## Kya badla
- Naye encrypted files (`.epro`) ka format EPR2 hai: key Argon2id se banti hai (32 MB, 3 passes, 1 lane). BouncyCastle
  mein pehle se hai, naya dependency nahi.
- Purane EPR1 files (PBKDF2-SHA256) waise hi khulte hain. Unhe kisi ne badla nahi.
- Decrypt dono formats pehchanta hai (header ka magic). Header ke KDF settings bounded hain (memory 8-64 MB, passes 1-10),
  taaki kharab file phone ko freeze na kare.
- Chunks (64 KB, AES-GCM, "last piece" flag) pehle se the, Wize ki chunked approach ke barabar. Unhe badla nahi.

## Compatibility
- Purane vault files nahi badalte. Vault ka password wahi hai. Purani files decrypt karke naye format mein dobara encrypt
  karna ho to wo alag kaam hai (abhi nahi).
- `VaultTest` ka helper ab explicitly PBKDF2 use karta hai, kyunki uske byte-offset tests EPR1 header (32 bytes) par based hain.

## Test checklist
1. Naya file encrypt karein: ".epro" file ka pehla chaar bytes "EPR2" hone chahiye (hex se dekh sakte hain).
2. Use decrypt karein: asli file wapas aani chahiye.
3. Purana (3.32 ya pehle ka) vault file kholein: wo pehle jaise khulna chahiye.
4. Galat password: "Wrong password", aur koi output file nahi banni chahiye.
5. Batch mein 20 files encrypt: har file ~1 second extra lega (Argon2). Ye expected hai.

## Jo nahi hua (Wize ke vault se baaki)
- Biometric unlock (Wize ka BiometricPrompt). Iske liye androidx.biometric aur keystore-bound key chahiye, alag round.
- StrongBox key. Hardware par ye bhi alag kaam hai.
- Purane EPR1 files ko migrate karna.
