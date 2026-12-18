# Opening this project in IntelliJ IDEA

1. **File > Open...** and choose the root `pom.xml` (NOT just the folder), then **Open as Project**.
2. If you opened the folder earlier, close it, delete the `.idea` folder, and reopen via `pom.xml`.
3. Maven tool window (right edge): if missing, right-click `pom.xml > Add as Maven Project`.
4. **File > Project Structure > Project SDK = 21.**
5. Run any `*Application` class (green arrow). Set `ANTHROPIC_API_KEY` / `OPENAI_API_KEY` in
   *Run > Edit Configurations > Environment variables*.
6. Command line alternative: `./mvnw -q -DskipTests compile` (wrapper included).

# Intentionally excluded
Fine-tuning / model training is ML, not covered here. Provider-hosted fine-tuning is just an API call; model
selection and evaluation (module 13) are what an AI engineer does first.
