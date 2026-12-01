from fastapi import FastAPI
from pydantic import BaseModel

VERSION = "0.1.0"

app = FastAPI(title="Triage Warden agent runtime", version=VERSION)


class Health(BaseModel):
    status: str
    version: str


@app.get("/health")
def health() -> Health:
    return Health(status="ok", version=VERSION)
