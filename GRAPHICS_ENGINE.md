# Phase 3 graphics engine

The full Voice surface uses hardware Canvas and a cached Android RuntimeShader on API 33+ when allowed by quality and actual hardware acceleration. The analytic surface derives depth from a front hemisphere, with bounded three-dimensional noise and domain warping rather than a ray march or bundled artwork. The shader adds colored folds, directional diffuse light, a soft edge and a separately controllable halo. Unsupported or rejected shader paths use the Canvas gradient/lighting fallback; neither renderer opens audio or starts a session.

The Home orb retains its Phase 2 composition. Voice retains an explicit older renderer option. Mini orbs use cached Compose Canvas painting with a tiny point set and a host-provided shared clock, so enabling a future list does not automatically start independent GPU loops.
