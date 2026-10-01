# Olli: character and animation brief

Water Buddy is an Android app that reminds people to drink water. The user looks after **Olli**, a baby otter who lives in a pond. The pond fills up as they drink, and Olli's mood follows their day. Olli is the product. People should want to open the app just to see Olli.

**Style (updated October 2026).** Characters are bold and flat, in the spirit of Duolingo: one simple chunky body shape, flat colours with a single darker shade shape and a soft highlight, huge shiny eyes with a white catchlight, rosy cheeks, no outlines. Motion is springy: squash and stretch on every hop, a little anticipation before big moves, overshoot then settle, expressions that switch instantly. The app already draws every buddy and animation this way in code (`android/feature/pet/BuddyArt.kt` and `BuddyMotion.kt`); install a debug build and open More → Play with Olli to see every emotion and move as a reference, and match its shapes, colours and timing.

**Backgrounds** are the opposite: painted and semi-realistic (soft light, hazy mountains, a pond that mirrors the land, grass in the wind), drawn in code today by `PondPainter.kt`. Flat characters stand on top of them.

Older references, for Olli's personality only: [app-screens-mockup.png](app-screens-mockup.png) and [overlay-mockup.png](overlay-mockup.png). Never realistic or scary characters.

**Emotions the app uses** (each needs an idle loop): happy, excited (star eyes, hopping), in love (heart eyes), laughing, surprised, shy (blushing, looking away), silly (wink, tongue out), curious (head tilt, one brow up), proud, thirsty (holding an empty glass), sleepy, dizzy (spiral eyes, stars circling), tired, full. **Moves:** boing (tap), giggle (belly tap), wave, dance, yawn, look around, drink, celebrate (jump and spin), squish and launch (press and hold), being stroked (leans in, hearts).

## Rules for every pose

- **Olli never suffers.** No crying in pain, fainting, getting sick or dying. The lowest moods are *sleepy* and *thirsty*. Thirsty means cute pleading, not distress.
- **Olli must read at thumbnail size.** The screen-edge version is shown at about 56 × 56 dp (roughly 150 × 150 px). The face and expression have to be clear at that size.
- **Olli always feels alive:** breathing, blinking every 3–6 s at random, small ear twitches, and fur, tail and ears lagging slightly behind body movement.

## Deliverables

We use **Rive** (rive.app). Please deliver the `.riv` export and the source `.rev` file, and use the artboard and input names below exactly, because the app code refers to them by name.

### 1. Artboard `Olli`: main character (priority 1)

Olli sitting in the pond water holding the fish, framed from the chest up in the water. Design size 512 × 512.

State machine `Olli` with these inputs:

| Input | Type | Meaning |
|-------|------|---------|
| `mood` | Number | Which mood to show (table below) |
| `tap` | Trigger | User tapped Olli: a quick cute reaction |
| `pet` | Trigger | User stroked Olli's head: leans into the hand, hearts |
| `drink` | Trigger | User logged a glass: splash, happy wiggle, then back to the current mood |
| `play` | Trigger | Plays with the fish: short fun loop |

| `mood` value | Mood | When the app uses it | Feeling |
|---|---|---|---|
| 0 | Happy | On track | Content, gentle smile |
| 1 | Thirsty | Behind on water | Big pleading eyes, holds up an empty glass |
| 2 | Tired | Just woke up | Droopy eyes, yawns, stretches |
| 3 | Food coma | After lunch | Full belly, slow blinks, pats tummy |
| 4 | Playful | Afternoon | Bouncy, splashes |
| 5 | Proud | Evening, goal nearly done | Chest out, beaming |
| 6 | Sleepy | Night | Eyes closed, curled up, slow breathing, "z" |
| 7 | Dusty | Not opened for days | A bit dusty and lonely, perks up when tapped |
| 8 | Celebrating | Daily goal reached | Jumps, splashes, sparkles |

Each mood needs a seamless idle loop and smooth transitions to and from every other mood.

### 2. Artboard `OlliPeek`: peeking from the screen edge (priority 1)

Olli clinging to the right edge of the phone screen, peeking over other apps (see the overlay mockup). The app mirrors it for the left edge. Design size 256 × 256, with Olli's back against the right edge of the artboard.

State machine `Peek` with these inputs:

| Input | Type | Meaning |
|-------|------|---------|
| `state` | Number | 0 hidden (slides out of view), 1 peek (only head and paws visible), 2 out (fully out holding a glass of water, asking), 3 celebrate (after drinking) |
| `mood` | Number | Same values as the table above; changes the face |
| `tap` | Trigger | Small reaction |

A **bottom-edge** version (Olli peeking up from the bottom of the screen) is a nice extra for later.

### 3. Still images (priority 1)

- **Notification avatars:** PNG, 192 × 192, transparent background, face and upper body. Three versions: thirsty, happy, sleepy.
- **App icon:** Olli's face on a water-blue background, delivered as separate foreground and background layers of 432 × 432 each (Android adaptive icon), keeping the face inside the central 264 × 264 circle.

### 4. Pond scene (priority 2)

The home-screen pond behind Olli, portrait 1080 × 2340, in separate layers (sky, far hills and waterfall, water, lily pads and plants in front) so the app can raise the water level between them. Themes: Default (spring), Cherry Blossom, Autumn, Winter.

### 5. More buddies (later, same format as `Olli`)

Froggy (tadpole → frog at a 7-day streak), duckling → duck (30 days), bunny, puppy, kitten, axolotl, koi. Each needs the same moods and inputs.

## Technical limits

- Keep each character's `.riv` under about 300 KB. The whole app has to stay under 20 MB.
- Prefer bones and mesh deformation over large bitmap sequences, and keep particle effects light. The edge version runs over other apps all day and must be gentle on the battery.
- Please test animations at 30 fps.

## Rights

The client needs **full ownership and commercial rights** to the character and all files, including the source files, for use in the app, store listings, marketing and merchandise.

## Suggested milestones

1. Character sheet: Olli front and three-quarter views plus the 9 expressions, as stills for approval.
2. `Olli` artboard with moods 0–8 and the `tap`, `pet` and `drink` triggers.
3. `OlliPeek` artboard, notification avatars and the app icon.
4. Pond scene (default theme), then the other themes.
