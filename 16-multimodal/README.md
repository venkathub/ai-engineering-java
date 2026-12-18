# 16 - Multimodal (Vision)

| Question | Answer |
|---|---|
| **What** | Send images (and later PDFs/audio) together with text to the model. |
| **Why** | Real inputs are screenshots, invoices, diagrams, photos - not only text. |
| **When** | Document understanding, UI/bug screenshots, visual QA, accessibility alt-text. |
| **Where** | `ChatClient...user(u -> u.text(..).media(mimeType, resource))`. |
| **Who** | Users upload files: validate type/size, scan for malware, strip metadata, mind privacy (faces, IDs). |
| **Which** | Claude supports image input; check provider docs for formats and size limits. |
| **How** | POST an image to `/describe` (multipart). |

Files: `VisionController`, `ImageUploadPolicy`.
