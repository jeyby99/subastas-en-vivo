// Each key is loaded once, so an entry that the team deletes does not come back. A new collection needs
// a new key to reach the databases that already exist.
const sampleContent = [
  {
    key: 'sample-content-loaded',
    uid: 'api::landing-section.landing-section',
    entries: [
      { title: 'Find your next auction', body: 'Explore upcoming auctions and discover items from local sellers.', position: 1 },
      { title: 'How it works', body: 'Choose an auction, review its details and place a bid when it opens.', position: 2 },
    ],
  },
  {
    key: 'sample-content-loaded',
    uid: 'api::featured-auction.featured-auction',
    entries: [
      { title: 'Vintage film camera', summary: 'A 35 mm camera with a prime lens and carrying case.', position: 1 },
      { title: 'Acoustic guitar', summary: 'A steel-string guitar with a solid spruce top.', position: 2 },
    ],
  },
  {
    key: 'info-pages-loaded',
    uid: 'api::info-page.info-page',
    // The same file that the landing page shows when it is built without the CMS (GPW-69).
    entries: require('../../landing/src/content/info-pages.json'),
  },
];

module.exports = {
  async bootstrap({ strapi }) {
    const seedStore = strapi.store({ type: 'core', name: 'jamstack-demo' });
    const pending = [];
    for (const collection of sampleContent) {
      if (!(await seedStore.get({ key: collection.key }))) pending.push(collection);
    }

    for (const { uid, entries } of pending) {
      const documents = strapi.documents(uid);
      for (const entry of entries) {
        const existing = await documents.findFirst({ filters: { title: entry.title } });
        if (!existing) await documents.create({ data: entry, status: 'published' });
      }
    }
    for (const { key } of pending) await seedStore.set({ key, value: true });
  },
};
