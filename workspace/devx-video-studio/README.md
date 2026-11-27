# DEVX Video Studio

Generated autonomously by DEVX AI.

## Architecture
- **UI Layer**: Jetpack Compose timeline editor with frame-accurate playhead, trim handles, and preview viewport.
- **Media Engine**: AndroidX Media3 Transformer pipeline for hardware-accelerated trim, concat, filter, and H.264/AAC export.
- **State**: Unidirectional MVVM (`EditorViewModel`) with undo/redo command stack.
