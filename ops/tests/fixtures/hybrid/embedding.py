"""Local-only E5 encoder for the disposable verification stack."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
import torch
from transformers import AutoModel, AutoTokenizer

torch.set_num_threads(4)
tokenizer = AutoTokenizer.from_pretrained('/model', local_files_only=True)
model = AutoModel.from_pretrained('/model', local_files_only=True).eval()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b'OK')

    def do_POST(self):
        try:
            length = int(self.headers.get('Content-Length', '0'))
            if not 0 < length <= 32000:
                raise ValueError('length')
            body = json.loads(self.rfile.read(length))
            text = body['text']
            prefix = 'passage: ' if body.get('document', False) else 'query: '
            if not isinstance(text, str) or not text.strip() or len(text) > 4000:
                raise ValueError('text')
            batch = tokenizer(prefix + text, return_tensors='pt')
            if batch.input_ids.shape[1] > 400:
                raise ValueError('token limit')
            with torch.inference_mode():
                hidden = model(**batch).last_hidden_state
                mask = batch.attention_mask[..., None]
                pooled = (hidden * mask).sum(1) / mask.sum(1)
                vector = torch.nn.functional.normalize(pooled)[0].tolist()
            data = json.dumps({'vector': vector}).encode()
            self.send_response(200)
        except (KeyError, ValueError, TypeError):
            data = b'{"error":"invalid input"}'
            self.send_response(400)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


HTTPServer(('0.0.0.0', 8091), Handler).serve_forever()
