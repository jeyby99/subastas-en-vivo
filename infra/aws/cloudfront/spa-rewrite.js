// CloudFront Function live-auctions-spa-rewrite (runtime cloudfront-js-2.0), GPW-138.
// Event: viewer request of the default (*) behavior only, so /api/* and /ws* keep their real 404s.
// A path whose last segment has no dot is a route of the React app, not a file: serve index.html
// and let React Router read the path. Files such as /assets/app.js pass through unchanged.
function handler(event) {
    var request = event.request;
    var lastSegment = request.uri.split('/').pop();
    if (lastSegment.indexOf('.') === -1) {
        request.uri = '/index.html';
    }
    return request;
}
