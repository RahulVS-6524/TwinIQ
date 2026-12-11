FROM python:3.12-slim

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

# Pre-fetch real-world datasets and pre-train ensemble at build time
RUN PYTHONPATH=/app python data/fetch_real_datasets.py && PYTHONPATH=/app python ml/trainer.py

EXPOSE 8000

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
