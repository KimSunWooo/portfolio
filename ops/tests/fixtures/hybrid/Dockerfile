FROM python:3.12-slim
RUN pip install --no-cache-dir torch==2.7.1+cpu --index-url https://download.pytorch.org/whl/cpu && \
    pip install --no-cache-dir transformers==4.53.3
COPY embedding.py /embedding.py
CMD ["python", "/embedding.py"]
