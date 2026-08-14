Place FinQA train.json (and optional splits) in this directory.

The default `finqa.dataset.path` in application.yml points to:
    data/finqa/train.json

You can override at startup with:
    --finqa.dataset.path=/absolute/path/to/your/file.json

Or set environment variable `FINQA_DATASET_PATH`.

The loader expects a JSON array of FinQA records. See
FinQAEntry.java for the supported schema (pre_text, post_text, table, qa).
