const { factories } = require('@strapi/strapi');

module.exports = factories.createCoreRouter('api::info-page.info-page', {
  only: ['find'],
  config: { find: { auth: false } },
});
