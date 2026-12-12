# shared

Code that every native app compiles in (each app's `project.yml` lists the folder as a source).

## DeviceSignIn

The one sign-in of ioStart, ioPix, ioNote, ioHealthSync, ioRecipe, ioMoney, ioDocs and ioThings: the same screen, wording and behaviour in each.

- Fields: **Server address** (the server's address for apps, e.g. `https://start-api.example.com`), **Name**,
  **Password**; a **Code** field appears only when the server answers that the account has two-step sign-in.
- `POST <app base>/api/auth/device` with `{name, password, code?, label, scope: ""}`. The app base is the address
  with the app's folder added (ioStart `/`, ioPix `/pix`, ioNote `/notes`, ioHealth `/health`, ioRecipe `/recipes`, ioMoney `/money`, ioDocs `/docs`, ioThings `/things`), not twice when the
  address already ends in it. ioPix, ioNote, ioHealth, ioRecipe, ioMoney, ioDocs and ioThings also try the plain address (an app on a hostname of its
  own) when the folder answers 404, and check with the new password that it really is that app.
- 200 → `{name, password, scope, user, settings}`: the app password goes in the Keychain (in the app group where
  widgets and extensions read it), the address and name in defaults. The typed password is never kept.
  401 with `twoStep` → the Code field; 401 → wrong name or password; 429 → wait `Retry-After` seconds;
  403 → the account has no access to the app.
- Every request after that: `Authorization: Bearer <app password>`.
- Sign out: `DELETE <app base>/api/auth/device` with the Bearer header, then the Keychain item is removed.
- A 401 later (the password was removed in Settings › Account): the sign-in screen again, address and name filled in.

### One sign-in for all the apps of a device

The iPhone and iPad apps share the sign-in, so the address, name and password are typed once per device:

- After a sign-in with the password, the app leaves its address (without the app's folder), name and app password
  in the Keychain group `69M2JRAT8P.net.iothing.suite` (`SharedSignIn`). Every iOS app lists that group in its
  `keychain-access-groups` entitlement, after its own group so its own items stay where they were.
- An app that was never signed in on this device signs itself in with it without a word:
  `POST <app base>/api/auth/device` with `{name, appPassword, label, scope: ""}` gets it an app password of its own
  (the server takes only a password a device sign-in made, with no limit, of the same person). ioNote and
  ioHealthSync do it at launch (their sign-in screen is opened from Settings); the others when the sign-in screen
  appears.
- An app that was signed in before (and signed out, or lost its password) does not: its sign-in screen offers
  **Sign In as <name>** above the fields, which are filled with the address and name.
- Signing out stays per app. The shared sign-in is forgotten when the app password it holds is given back or no
  longer taken, and the next sign-in with a password leaves a new one.
- The Mac and Apple TV apps are signed without the group: they neither read nor leave one.
