# ExplorerPro 3.39.2: unit-test fixes

Release build pass ho gaya tha. Debug unit tests mein 3 fail the; ye sab tests ki expectations theek karne ke liye hain,
app ka behaviour nahi badla.

- `AgentToolsTest.aPathOutsideTheStorageIsRefused`: "/etc/passwd" storage ke andar resolve hota hai (leading "/" hata kar),
  isliye test ab ye check karta hai ki wo storage ke andar hi rahe.
- `VaultTest`: round-count tests (`aTypedPasswordGetsTheCurrentRoundCount...`, `aRoundCountOutOfRange...`) PBKDF2 format
  mangte hain, kyunki `rounds` sirf PBKDF2 mein use hota hai; naye files Argon2id mein banate hain.
- `ObbInstallerTest`: `parentFile` nullable hai, `!!` lagaya.

Dhyan: `TarTest.kt:30` ka warning purana hai (ExplorerPro ke original code mein), wo chhoda hai.

Warnings `CastFileServer.kt:38` aur `ZoomImageView.kt:216` bhi purane hain, app code mein kuch nahi badla.
