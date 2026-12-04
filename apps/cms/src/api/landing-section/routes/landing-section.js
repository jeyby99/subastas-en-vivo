const { factories } = require('@strapi/strapi');

module.exports = factories.createCoreRouter('api::landing-section.landing-section', {
  only: ['find'],
  config: { find: { auth: false } },
});
