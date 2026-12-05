import {DocumentNode} from 'graphql';

/**
 * The test helper mutations accept a node name of 1 to 64 letters, digits, '-' or '_', and
 * createTestVersions accepts a version count from 0 to 100. Any other value returns a GraphQL
 * error and leaves the test folder unchanged.
 */
describe('Versions Cleaner - test helper input checks', () => {
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const createTestVersions: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/mutation/createTestVersions.graphql');
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const createReferencedOrphanHistory: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/mutation/createReferencedOrphanHistory.graphql');
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const deleteTestNode: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/mutation/deleteTestNode.graphql');
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const getVersionCount: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/query/getVersionCount.graphql');
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const historyExists: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/query/historyExists.graphql');
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const getChildNames: DocumentNode = require('graphql-tag/loader!../fixtures/graphql/query/getChildNames.graphql');

    const PARENT_PATH = '/sites/systemsite/contents';
    const PREFIX = 'vc-test-';

    const PLAIN_NAME = 'history-check_1';
    const LONGEST_NAME = 'history-' + 'x'.repeat(56);
    const REFERENCED_NAME = 'history-check_2';
    const DELETED_NAME = 'history-check_3';
    const MAX_COUNT_NAME = 'history-count_max';
    const HIGH_COUNT_NAME = 'history-count_high';
    const NEGATIVE_COUNT_NAME = 'history-count_negative';
    const REFUSED_NAMES = ['R&D team', 'R&D team/notes', 'reports/2024', 'history-' + 'x'.repeat(57)];

    type GqlError = {message: string};
    type GqlResult = {graphQLErrors?: GqlError[]; errors?: GqlError[]};

    const errorsOf = (result: GqlResult) => result.graphQLErrors ?? result.errors ?? [];

    const expectRefused = (result: GqlResult, label: string) => {
        const errs = errorsOf(result);
        expect(errs, `${label}: GraphQL errors`).to.have.length.greaterThan(0);
        expect(errs.map(e => e.message).join(' '), `${label}: error message`).not.to.contain('Permission denied');
    };

    const childNames = () =>
        cy.apollo({query: getChildNames, variables: {path: PARENT_PATH}})
            .its('data.jcr.nodeByPath.children.nodes')
            .then((nodes: Array<{name: string}>) => nodes.map(n => n.name));

    const expectNoChildStartingWith = (names: string[], start: string) => {
        const matches = names.filter(n => n.startsWith(start));
        expect(matches, `children starting with "${start}"`).to.have.length(0);
    };

    before(() => {
        cy.login();
    });

    after(() => {
        [PLAIN_NAME, LONGEST_NAME, REFERENCED_NAME, `${REFERENCED_NAME}-ref`, DELETED_NAME, MAX_COUNT_NAME].forEach(name => {
            cy.apollo({mutation: deleteTestNode, variables: {name}});
        });
    });

    it('creates history for a plain node name', () => {
        cy.apollo({mutation: createTestVersions, variables: {name: PLAIN_NAME, versionCount: 3}})
            .its('data.versionsCleaner.createTestVersions')
            .should('be.a', 'string');

        cy.apollo({query: getVersionCount, variables: {nodePath: `${PARENT_PATH}/${PREFIX}${PLAIN_NAME}`}})
            .its('data.versionsCleaner.versionCount')
            .should('eq', 3);

        childNames().should('include', `${PREFIX}${PLAIN_NAME}`);
    });

    it('creates history for a node name of 64 characters', () => {
        expect(LONGEST_NAME).to.have.length(64);

        cy.apollo({mutation: createTestVersions, variables: {name: LONGEST_NAME, versionCount: 1}})
            .its('data.versionsCleaner.createTestVersions')
            .should('be.a', 'string');

        childNames().should('include', `${PREFIX}${LONGEST_NAME}`);
    });

    it('refuses a node name outside the allowed characters', () => {
        REFUSED_NAMES.forEach(name => {
            cy.apollo({mutation: createTestVersions, variables: {name, versionCount: 3}})
                .then((result: GqlResult) => expectRefused(result, name));
        });

        childNames().then(names => {
            expectNoChildStartingWith(names, `${PREFIX}R&D`);
            expectNoChildStartingWith(names, `${PREFIX}reports`);
            expectNoChildStartingWith(names, `${PREFIX}${REFUSED_NAMES[3]}`);
        });
    });

    it('creates a referenced history for a plain node name', () => {
        cy.apollo({mutation: createReferencedOrphanHistory, variables: {name: REFERENCED_NAME}})
            .its('data.versionsCleaner.createReferencedOrphanHistory')
            .should('be.a', 'string')
            .then(historyId => {
                cy.apollo({query: historyExists, variables: {historyId}})
                    .its('data.versionsCleaner.historyExists')
                    .should('eq', true);
            });

        childNames().should('include', `${PREFIX}${REFERENCED_NAME}-ref`);
    });

    it('refuses a referenced history for a node name outside the allowed characters', () => {
        REFUSED_NAMES.forEach(name => {
            cy.apollo({mutation: createReferencedOrphanHistory, variables: {name}})
                .then((result: GqlResult) => expectRefused(result, name));
        });

        childNames().then(names => {
            expectNoChildStartingWith(names, `${PREFIX}R&D`);
            expectNoChildStartingWith(names, `${PREFIX}reports`);
            expectNoChildStartingWith(names, `${PREFIX}${REFUSED_NAMES[3]}`);
        });
    });

    it('deletes the node of a plain node name', () => {
        cy.apollo({mutation: createTestVersions, variables: {name: DELETED_NAME, versionCount: 1}})
            .its('data.versionsCleaner.createTestVersions')
            .should('be.a', 'string');

        cy.apollo({mutation: deleteTestNode, variables: {name: DELETED_NAME}})
            .its('data.versionsCleaner.deleteTestNode')
            .should('eq', true);

        childNames().should('not.include', `${PREFIX}${DELETED_NAME}`);
    });

    it('refuses to delete a node name outside the allowed characters', () => {
        REFUSED_NAMES.forEach(name => {
            cy.apollo({mutation: deleteTestNode, variables: {name}})
                .then((result: GqlResult) => expectRefused(result, name));
        });
    });

    it('refuses a version count above 100', () => {
        cy.apollo({mutation: createTestVersions, variables: {name: HIGH_COUNT_NAME, versionCount: 101}})
            .then((result: GqlResult) => expectRefused(result, 'versionCount 101'));

        childNames().should('not.include', `${PREFIX}${HIGH_COUNT_NAME}`);
    });

    it('refuses a negative version count', () => {
        cy.apollo({mutation: createTestVersions, variables: {name: NEGATIVE_COUNT_NAME, versionCount: -1}})
            .then((result: GqlResult) => expectRefused(result, 'versionCount -1'));

        childNames().should('not.include', `${PREFIX}${NEGATIVE_COUNT_NAME}`);
    });

    // 100 check-ins take longer than the default command timeout
    it('creates 100 versions for the largest version count', {defaultCommandTimeout: 120000}, () => {
        cy.apollo({mutation: createTestVersions, variables: {name: MAX_COUNT_NAME, versionCount: 100}})
            .its('data.versionsCleaner.createTestVersions')
            .should('be.a', 'string');

        cy.apollo({query: getVersionCount, variables: {nodePath: `${PARENT_PATH}/${PREFIX}${MAX_COUNT_NAME}`}})
            .its('data.versionsCleaner.versionCount')
            .should('eq', 100);
    });
});
