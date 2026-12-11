from pathlib import Path
import shutil
import uuid


class WorkspaceTemp:
    def __init__(self):
        self.path = Path(__file__).resolve().parent.parent / 'data' / ('test-' + uuid.uuid4().hex)
        self.path.mkdir(parents=True)
        self.name = str(self.path)

    def __enter__(self):
        return self.name

    def __exit__(self, *args):
        self.cleanup()

    def cleanup(self):
        shutil.rmtree(self.path)
