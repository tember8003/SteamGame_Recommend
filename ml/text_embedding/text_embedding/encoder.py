import numpy as np

DEFAULT_MODEL_ID = "BAAI/bge-m3"
MAX_SEQ_LENGTH = 512


class Encoder:
    # 오프라인 평가와 같은 bge-m3 정규화 1024차원 설정을 유지한다
    def __init__(self, model_id: str = DEFAULT_MODEL_ID, device: str = "cpu", fp16: bool = False):
        import torch
        from sentence_transformers import SentenceTransformer

        use_fp16 = bool(fp16) and device != "cpu"
        model_kwargs = {"torch_dtype": torch.float16} if use_fp16 else {}
        self.batch_size = 32 if device != "cpu" else 8
        self.model = SentenceTransformer(model_id, device=device, model_kwargs=model_kwargs)
        self.model.max_seq_length = MAX_SEQ_LENGTH

    def encode(self, docs: list[str]) -> np.ndarray:
        if not docs:
            return np.empty((0, 1024), dtype=np.float32)
        vectors = self.model.encode(
            docs,
            batch_size=self.batch_size,
            normalize_embeddings=True,
            convert_to_numpy=True,
            show_progress_bar=False,
        )
        return np.asarray(vectors, dtype=np.float32)
