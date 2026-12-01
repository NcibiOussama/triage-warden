from fastapi.testclient import TestClient

from app.main import VERSION, app

client = TestClient(app)


def test_health_reports_ok_and_the_version():
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok", "version": VERSION}
