# Demo photography

The fictional instructor and studio imagery were generated with AI. Replace them with approved client images before launch. These images do not document a real class or student endorsement.

The hero uses 1122px and 640px widths with the same framing. When replacing it, update both files or clear `heroSmall`. The six square WebP covers are named after programme slugs and also appear in the practice selector. Update both PROGRAMMES and NEEDS for custom paths. Empty photo paths restore line art. The closing banner uses a 3:1 landscape photo with the subject on the right.

## Art direction

Start every prompt with the same description so the instructor stays consistent.
If your image tool supports a reference image, reuse the first result for the others.

**Base:** photorealistic editorial photo of a fictional Indian woman yoga instructor,
about 32, hair in a low bun, natural skin, modest sage and ivory yoga clothing, soft
morning light, linen curtains, wooden floor, indoor plants, no text, 4:5 portrait.

| File in `frontend/public/photos/` | Add to the base | Setting in `brand.ts` |
| --- | --- | --- |
| `hero.webp` | seated meditation, full body, head well inside the frame | `photos.hero` |
| `portrait.webp` | smiling, waist-up portrait | `photos.portrait` |
| `challenge.webp` | gentle morning stretch | `photos.challenge` |
| `finale.webp` | rolled mat and window, wide shot | `photos.finale` |

Example: `hero: 'photos/hero.webp'`.

Check hands and poses closely, label the images as AI-generated, check the tool's
commercial-use terms, and use real photos of the actual instructor for a live client.
