// CloudFront Function live-auctions-api-same-origin (runtime cloudfront-js-2.0), GPW-138.
// Event: viewer request of the /api/* and /ws* behaviors.
// The web app calls /api and /ws on its own host, so that is not a cross-site request. The API
// only knows the origins in APP_CORS_ALLOWED_ORIGINS, not the CloudFront host, so drop Origin
// when it is this same host. Any other site keeps its Origin and the API still rejects it.
function handler(event) {
    var request = event.request;
    var origin = request.headers.origin;
    if (origin && request.headers.host && origin.value === 'https://' + request.headers.host.value) {
        delete request.headers.origin;
    }
    return request;
}
