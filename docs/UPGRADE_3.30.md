# ExplorerPro 3.30.0: contacts, call log aur SMS backup/restore

Build status: compile nahi hua hai (yahan SDK nahi). Structural checks pass hain (brackets, XML, resource names,
binding IDs, class file names). Pehle `build-apk` aur `test` job dekhein.

## Kya hai

| Data | Backup format | Restore | Zaroori permission | Kya bachta hai |
|---|---|---|---|---|
| Contacts | vCard 3.0 (`.vcf`) | Naye contacts add hote hain; naam ya phone number pehle se ho to skip | READ / WRITE_CONTACTS | Naam, phone, email, company, note (photo nahi) |
| Call log | CSV | Number, time aur type same ho to skip | READ / WRITE_CALL_LOG | Number, date, duration, type, naam |
| Text messages | CSV | Address, time, type aur body same ho to skip. **Sirf default SMS app** mein likha ja sakta hai | READ_SMS (restore mein default role) | SMS (MMS nahi) |

Restore ke liye ExplorerPro pehle default SMS app banta hai (Android ka rule). Restore ke baad "pichhla SMS app wapas
set karein?" dialog aata hai. Default banne ke liye ye receivers aur service zaroori hain: `SmsDeliverReceiver`
(incoming messages inbox mein rakhta hai), `MmsReceiver`, `RespondViaMessageService`, aur `ComposeStubActivity`.

## Zaroori jaankari

- Android 13 aur naye par sideloaded app ke liye SMS aur call log permissions "restricted" hoti hain. Pehle App info mein
  teen dots se "Allow restricted settings" chunein.
- Backup plain text hai, encrypted nahi. Files sirf is phone par hain aur kahin bheji nahi jaati.
- Google Play policy: SMS aur call log permissions sirf default app ke liye allow hoti hain. Play Store par ye feature
  declaration form aur review maangega. Sideload APK mein ye bina rok ke chalega.

## Test checklist

1. Contacts: backup lein, phir kuch contacts delete karke restore karein. Sirf wahi wapas aane chahiye.
2. Call log: backup, phir restore dobara: duplicates nahi banne chahiye.
3. Messages: restore par default SMS app ka dialog aana chahiye. Haan karne ke baad restore hona chahiye, aur "pichhla
   app wapas set karein" dialog aana chahiye. Galti se cancel karne par bhi aisa hona chahiye.
4. Permission na dene par "Permission was not given" aana chahiye.
5. Default SMS app ban kar koi naya SMS aaye to wo inbox mein dikhna chahiye (receiver ke through).

## Jo nahi hua

- MMS (photo wale messages) backup aur restore.
- Backup ka encryption (password). Alag kaam hai.
- Messages ka apna UI: ExplorerPro SMS app nahi hai, sirf restore ke samay default banta hai.
