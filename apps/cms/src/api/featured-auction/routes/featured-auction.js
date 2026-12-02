const { factories } = require('@strapi/strapi');

module.exports = factories.createCoreRouter('api::featured-auction.featured-auction', {
  only: ['find'],
  config: { find: { auth: false } },
});
