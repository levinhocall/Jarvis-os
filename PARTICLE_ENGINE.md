# Phase 3 particle engine

The full orb samples a deterministic three-dimensional distribution with near/mid/far projection and depth-dependent size and opacity. A stable prefix of samples means reducing quality does not regenerate positions. Measured input can affect displacement and focal energy, and an actual processing state can affect convergence. Reusable arrays and batched Canvas strokes avoid creating objects per particle; the small Dot component does not run the full engine.

Full-surface ceilings are 64, 320, 768 and 1536 points before the density preference and reduced-motion cap. These are capacity limits, not claims about drawable frame rate on a given device.
