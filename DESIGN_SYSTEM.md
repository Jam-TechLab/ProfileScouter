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
- Icons: retain the camera and conversation navigation vectors. Keep text labels;
  do not add decorative icons, emoji, badges or English filler.

## Screens

- Navigation: Camera / People / Settings are separate top-level destinations.
  Profiles, including your own, belong under People. Settings contains connection,
  recording duration and camera display preferences. No address fields in profile forms.
- Camera: compact lower control area, no duplicate settings sheet.
  Recording is the primary action after connecting. Recognition pause/resume is
  secondary. Hide repetitive aiming instructions when profiles are present.
- Spatial profile: name, optional affiliation, optional three-line conversation
  preview. Omit empty fields; measure height from rendered text. The tap target
  uses that same height. Tap a matched profile to read the full text. Keep diagnostics
  hidden by default. Do not change world positioning or clamp profiles into view.
- People: round cached face photos and centered names in three columns, without
  individual card backgrounds or repeated action labels.
- History: timestamp and summary form a single item; latest first. Connection URL
  and fetch metadata are available under a secondary disclosure. Cache failure
  notices remain visible. Do not close scrollable history with a vertical swipe.
- Registration: retain real form validation and the three-photo submission flow.
  In-app CameraX capture starts with the front camera on every opening and keeps
  the head-direction instructions visible. A rear-camera switch is optional.
  The front preview is mirrored; saved photos explicitly disable horizontal mirroring.
  Use the same configured server as recognition and history. Existing people are
  edited using their ID, never by registering again. The update API awaits PC implementation.
  New registration starts with mandatory X authentication before profile input.
- X linking: explain data use and browser authorization briefly. Use the same PC
  connection as recognition and history. Validate the registration session on return;
  opening the browser alone does not prove successful linking. Show the X account
  and draft as separate sections, with explicit buttons to apply the contents.
  Summary loading does not block input or photos. Failure offers manual input and
  retry. Keep authorization errors separate from summary failure; do not invent a draft.

## Validation

Build and unit tests check implementation, not visual quality. Check the Pixel 8a
with light/dark camera scenes, multiple people, missing affiliation, long Japanese
names and summaries, larger system fonts, and the keyboard open.
Color contrast calculations concern specified surfaces; moving camera backgrounds
and actual rendering still need device review. Do not claim a visual pass from a build.

No decorative motion is added. Keep standard control feedback; AR movement follows
the existing tracking pipeline.
