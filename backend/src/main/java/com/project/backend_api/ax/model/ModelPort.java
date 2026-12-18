package com.project.backend_api.ax.model;

interface ModelPort<Request, Reply> {
    Reply propose(Request request);
}
