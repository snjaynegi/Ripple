# Play Console forms: suggested answers

Answers for Play Console → Policy → App content. Check each one against the app before you submit.

## Data safety

- Does your app collect or share any of the required user data types? **No**
- Is all of the user data collected by your app encrypted in transit? Not asked once you answer No.
- Result: the listing shows "No data collected" and "No data shared with third parties".

Why: the release build has no INTERNET permission (only ACCESS_NETWORK_STATE, added by the Media3 library), so the app can't send data off the device. Settings and playback positions are stored only on the phone, which Google doesn't count as collection.

## Privacy policy

Publish `privacy-policy.md` at a public web address and paste the link. The GitHub repo is private, so the file can't be linked from there.

## Ads

- Does your app contain ads? **No**

## App access

- **All functionality is available without special access** (no login).

## Content rating (IARC questionnaire)

- Category: **All other app types**, or Reference/Music if offered
- Violence, sexual content, profanity, drugs, gambling: **No** to all
- Users can interact or share content with each other? **No**
- Shares the user's current location? **No**
- Allows digital purchases? **No**
- Expected rating: Everyone / PEGI 3 / IARC 3+

## Target audience and content

- Target age groups: **13–15, 16–17, 18 and over** (don't pick under-13 groups: they bring in the Families policy)
- Could the app appeal to children? **No**

## Sensitive permissions

### Photo and video permissions (READ_MEDIA_VIDEO)
Ripple is a video player, and playing the user's own videos is its core function. Suggested text:

> Ripple is a music and video player. It reads the user's own video files to list them by folder and play them, which is a core feature of the app. Videos are read only on the device and never leave it.

### Foreground service (FOREGROUND_SERVICE_MEDIA_PLAYBACK)
- Type: **Media playback**
- Description:

> Ripple keeps playing music when the user leaves the app or turns off the screen, with controls in the notification and on the lock screen. Playback starts only when the user presses play.

- Google asks for a short video link that shows the feature: record the screen playing a song, going to the home screen, and using the notification controls. Upload it to YouTube as unlisted.

## News app, government app, financial features, health

- **No** to all.

## Release setup

- **Play App Signing: on** (Google keeps the app signing key; your keystore becomes the upload key).
- Track order: **Closed testing** (12 or more testers opted in for 14 days in a row), then apply for **Production**.
- Countries: pick the countries you want, or all.
