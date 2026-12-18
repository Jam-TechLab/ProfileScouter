# Profile Scouter design system

Material 3 and the system sans-serif font are the foundation. Compose renders
controls and history; Canvas renders profiles beside people in the AR view.

## Product direction

- Product: identify a person and recall their profile and previous conversations.
- Character: calm, approachable, readable.
- Setting: real people and the camera scene lead; controls occupy less space.
- Main experience: information appears beside the person being recognized.
- Signature: the same name/profile/conversation hierarchy connects spatial
  profiles to the face-photo directory and shared conversation history.

## Change workflow

Before a visual redesign, audit issues by screen location and present the five
direction lines above for approval. After approval, work in this order:
spacing, color, icons, wording, typography, layout, details, visuals, motion.
At the end, ask whether replacing the product name would leave the design intact.
Generic controls can be shared; the main screen and hierarchy must serve this product.

## Tokens and roles

- Spacing: `ScouterSpace` defines 4/8/16/24/32 dp. Page edges use 24 dp,
  component padding 16 dp, nearby related text 4/8 dp, sections 24 dp.
- Color: a light neutral palette. Blue identifies actions and selection;
  regular headings and dates use neutral text. Errors use `errorContainer` /
  `onErrorContainer`. Recording is explicitly labelled, not communicated by color alone.
- Camera overlays: compact, 96%-opaque light controls for contrast over real
  scenes; 88%-opaque profile surfaces retain the established AR presentation.
  No blur, colored glow, decorative gradients or shadows.
- Text: `Type.kt` specifies system sans-serif, normal body text, medium titles,
  and explicit label roles. Avoid heavy Japanese headlines. Use matching `on…`
  text colors. AR text uses the same size roles, respects font scaling and uses
  a medium name weight with extra line spacing.
- Shapes: 8/12/16/24/28 dp. Group only related controls. Descriptions and notices
  do not each get a card. Error backgrounds remain distinct.
- Icons: keep destination labels in the bottom navigation. Familiar actions use
  consistent vector icons: microphone/stop, pause/play, back, refresh, close,
  camera switch and shutter. Icon buttons have at least 48 dp touch targets,
  action-specific screen-reader names and long-press tooltips. No decorative icons.

## Screens

- Navigation: Camera / People / Settings are separate top-level destinations.
  On first use, offer registration by default before the camera. If the PC address
  is missing, connect first and continue to registration only after a successful
  check. Provide "Set up later" on connection and "Register later" on registration.
  Both explicit skip and completion lead to Camera and end the first-use prompt;
  later launches open Camera. Existing registered users keep their usual start.
  A deferred profile remains reachable from the explicit People registration entry.
  Profiles, including your own, belong under People. Settings contains connection,
  recording duration and camera display preferences. No address fields in profile forms.
  PC connection opens as a normal detail page with a back arrow, matching the
  profile flow. Return to the actual calling destination, including Camera.
  The connection check keeps back disabled while running. Do not use a bottom sheet.
- Camera: a compact lower control area with a central 64 dp microphone/stop
  button. Its position stays fixed as the action changes. Pause/play is secondary
  on the left; PC connection is on the right. Show short off/waiting/recording states,
  elapsed time and the current person's name. Active recording changes shape,
  color and text; color alone never communicates it. Remove repetitive aiming text
  and full-width action labels. Keep actionable errors and optional diagnostics.
- Spatial profile: name, optional affiliation, optional three-line conversation
  preview. Omit empty fields; measure height from rendered text. The tap target
  uses that same height. Tap a matched profile to read the full text. Keep diagnostics
  hidden by default. Do not change world positioning or clamp profiles into view.
- People: an explicit profile-registration entry sits above the encountered-person
  directory, with "X linking / face photos" as its supporting purpose. Once registered,
  it becomes a profile entry with the saved name. Keep self-management distinct from
  viewing encountered people. Use round cached photos and centered names in three
  columns for the directory, without individual backgrounds or repeated action labels.
- History: timestamp and summary form a single item; latest first. Connection URL
  and fetch metadata are available under a secondary disclosure. Cache failure
  notices remain visible. Do not close scrollable history with a vertical swipe.
- Registration: retain real form validation and the three-photo submission flow.
  Split new registration into X linking / profile / face photos / review. Show the
  current stage with a number and name as well as a progress bar. Keep one primary
  action at the bottom; back returns to the previous stage without discarding input.
  Profile editing uses profile / review and preserves the existing person ID.
  Show the three directions as equally sized tap targets, with a photo or face cue.
  Completed photos use a check and explicit text; incomplete photos use a camera
  and action text. Do not rely on green/red, pale color differences or border color.
  In-app CameraX capture starts with the front camera on every opening and keeps
  the head-direction instructions visible. A rear-camera switch is optional.
  The front preview is mirrored; saved photos explicitly disable horizontal mirroring.
  A central shutter and adjacent camera-switch button replace wide text buttons.
  Use the same configured server as recognition and history. Existing people are
  edited using their ID, never by registering again. The update API awaits PC implementation.
  New registration starts with mandatory X authentication before profile input.
- X linking: explain data use and browser authorization briefly. Use the same PC
  connection as recognition and history. Validate the registration session on return;
  opening the browser alone does not prove successful linking. Show the X account
  and draft as separate sections, with explicit buttons to apply the contents.
  Summary loading does not block input or photos. Failure offers manual input and
  retry. Keep authorization errors separate from summary failure; do not invent a draft.
  Keep X account switching and alternate input sources in an overflow menu.
  The account's real display name and draft are visible before explicit application;
  application shows a check and text, and never overwrites input automatically.
  Text counters appear near their limits rather than on every empty field.
- Settings: show time choices and setting names directly. Expand recording
  behavior explanations from the information icon instead of displaying every
  paragraph by default. Openable rows use chevrons rather than repeated "Open" text.

## 2026-12-11 interaction refinement

Approved direction: the person and real scene lead, while familiar shapes and
immediate state changes explain the controls. Users should not need to read a
paragraph before acting. Preserve names, times, form labels, capture direction
and consequential-action confirmations where icons cannot communicate the meaning.
Product-name substitution check: generic icons are intentionally shared, while
the central recording state, person beside the camera and person-specific history
remain tied to this product's encounter workflow.

## Registration: color, shape and type roles

- Blue indicates primary progress/actions and selection. Neutral surfaces and text
  carry readable content and waiting states. Red signals attention: active recording
  uses a stop button and recording label; errors use a notice/cause and next action.
  Never communicate their different meanings by hue alone. Completion uses a check and text
  rather than adding another color. Loading uses progress and a short message.
- Bordered text fields identify editable content. Bordered photo tiles identify
  tappable capture areas. Read-only profile review is open text and a face photo,
  without another enclosing card. Reuse the established corner sizes and spacing.
- Keep system sans-serif, medium 22 sp titles, regular 16 sp body text and 14 sp
  secondary descriptions. Preserve Japanese line height and allow wrapping/scaling.
- Keep the light neutral palette instead of introducing arbitrary new accent colors.
  Calculated specified-color contrast: primary #3D5F93 on white 6.45:1, secondary text
  #555F70 on white 6.45:1, body #20242C on background #F7F8FA 14.64:1. These values
  concern opaque specified surfaces, not a device/vision-simulation validation.
- Completion has a check and a short outcome. Omit DB configuration and other
  implementation explanations from the success screen.

First-use validation on a device: an unconfigured/unregistered install should open
PC connection; successful connection should continue to X registration; "Register
later" should reach Camera and not recur on restart. Registered users and returning
X callbacks must retain their normal routes. Back from an in-progress registration
must preserve the existing discard confirmation. These routes still need device review.

## Validation

Navigation references: the HQ catalog's Jakob's Law and Law of Proximity informed
consistent detail navigation and grouping registration separately from encountered
people. Apple's Contacts guide was also reviewed for its distinct creation action.
The references were read as published text, not a visual inspection of their apps.
Keep this app's three destinations and mandatory-X registration flow; do not copy
another app's appearance or infer that a named principle proves usability.

https://lawsofux.com/jakobs-law/
https://lawsofux.com/law-of-proximity/
https://support.apple.com/en-au/guide/iphone/iph3e0ca2db/ios

Build and unit tests check implementation, not visual quality. Check the Pixel 8a
with light/dark camera scenes, multiple people, missing affiliation, long Japanese
names and summaries, larger system fonts, and the keyboard open.
Color contrast calculations concern specified surfaces; moving camera backgrounds
and actual rendering still need device review. Do not claim a visual pass from a build.

No decorative motion is added. Keep standard control feedback; AR movement follows
the existing tracking pipeline.
