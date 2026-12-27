# ExplorerPro 3.35.0: vault biometric unlock aur archive file view

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain. Pehle `build-apk` aur `test` job dekhein.
Nayi dependency: `androidx.biometric:biometric:1.1.0`.

## 1. Vault fingerprint / face unlock (Wize se)
- Vault ke menu mein "Turn on fingerprint or face unlock". Pehli baar ek biometric check hota hai, phir ye on hota hai.
- Vault kholne par BiometricPrompt aata hai. Cancel, lockout ya galat finger par PIN/pattern wali credential screen aati hai.
- Gate: AndroidKeyStore ki AES key jo har use par strong biometric maangti hai (`setUserAuthenticationRequired`, Android 11+
  par `setUserAuthenticationParameters(0, BIOMETRIC_STRONG)`). Biometrics badalne par key kho jaati hai; tab feature band ho
  jaata hai aur message aata hai.
- Ye vault ki encryption key ko nahi badalta. Ye us screen ke aage ek gate hai, jaise pehle credential screen tha. Vault ki
  files ki key abhi bhi device-bound hai. Poori key-level binding (har file operation par biometric) alag kaam hai.

## 2. Archive ko folder ki tarah dekhna (Material Files se, read-only)
- `ArchiveFileSource`: ek ZIP ko folders aur files ke tree ki tarah padhta hai, wahi `FileSource` interface jo remote
  sources use karte hain (list, stat, openRead). Index ek baar banta hai, file badalne par dobara.
- Ye ek building block hai. Abhi koi menu entry isse nahi kholti.

## Jo abhi nahi hua (Material Files ke archive provider se)
- 7z, tar aur RAR ke liye file-system view (sirf ZIP hai).
- Random-access reading (Material ka SeekableByteChannel): Java ZIP API entry ka offset nahi deta, isliye seek ke liye
  entry shuru se padhni padti hai.
- Archive ke andar likhna aur file operations (copy/move/delete) poore job system ke saath. Abhi ArchiveEdit hi karta hai.

## Test checklist
1. Vault menu: "Turn on fingerprint or face unlock". Biometric set na ho to "No fingerprint or face is set up" aana chahiye.
2. Turn on karne ke baad vault band karke kholen: fingerprint/face prompt aana chahiye. Cancel par PIN/pattern screen.
3. Phone par fingerprint add/remove karein: vault kholne par "Your fingerprints or face changed" message aana chahiye.
4. Turn off karne par sirf PIN/pattern se khulna chahiye.
