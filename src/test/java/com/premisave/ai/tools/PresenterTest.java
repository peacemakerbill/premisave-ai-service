package com.premisave.ai.tools;

import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresenterTest {

    @Test
    void aPaymentListsItsPlainFactsAndLeavesOutTheTechnicalOnes() {
        Presenter.View v = Presenter.of("call_api", Js.parse("{\"service\":\"wallet\",\"method\":\"POST\",\"path\":\"/wallet/transfer\","
                + "\"body\":{\"recipientAccountNumber\":\"ACC1\",\"amount\":500,\"currency\":\"KES\",\"reference\":\"3f2a-uuid\",\"callbackUrl\":\"https://x\","
                + "\"pin\":\"1234\",\"note\":\"rent\",\"beneficiary\":{\"fullName\":\"Jane\",\"password\":\"p\"}}}"), Risk.MONEY);
        String shown = v.details().stream().map(d -> d.label + "=" + d.value).reduce("", (a, b) -> a + b + ";");
        assertEquals("money", v.kind());
        assertEquals("Move money", v.title());
        assertTrue(shown.contains("Amount=500") && shown.contains("Currency=KES") && shown.contains("Recipient account number=ACC1") && shown.contains("Beneficiary full name=Jane"), shown);
        for (String hidden : new String[] {"3f2a-uuid", "callback", "1234", "password", "pin", "/wallet", "POST"}) {
            assertFalse((shown + v.title()).contains(hidden), hidden + " in " + shown);
        }
    }

    @Test
    void aLookupShowsNoFactsAndNoEndpoint() {
        Presenter.View v = Presenter.of("call_api", Js.parse("{\"service\":\"listing\",\"method\":\"GET\",\"path\":\"/listings/{id}\",\"path_params\":{\"id\":\"abc\"}}"), Risk.READ);
        assertEquals("lookup", v.kind());
        assertEquals("Look up information in listings", v.title());
        assertTrue(v.details().isEmpty());
    }

    @Test
    void anEmailListsToSubjectAndMessage() {
        Presenter.View v = Presenter.of("send_email", Js.parse("{\"to\":\"jane@example.com\",\"subject\":\"Rent\",\"body\":\"Hello Jane\"}"), Risk.EMAIL);
        assertEquals("email", v.kind());
        assertEquals(3, v.details().size());
        assertEquals("To", v.details().get(0).label);
    }

    @Test
    void labelsAreReadable() {
        assertEquals("Account number", Presenter.label("accountNumber"));
        assertEquals("Account number", Presenter.label("account_number"));
        assertEquals("Phone", Presenter.label("PHONE"));
    }

    @Test
    void aFailedRequestIsDescribedByWhatHappenedNotByTheServicesWords() {
        ToolCallRecord r = new ToolCallRecord();
        r.name = "call_api";
        r.status = ToolCallRecord.DONE;
        r.output = "{\"status\":500,\"ok\":false,\"body\":{\"trace\":\"java.lang.NullPointerException at com.premisave\"}}";
        assertEquals("ERROR", Presenter.status(r));
        assertEquals("The service is not available right now", Presenter.result(r));
        r.status = ToolCallRecord.DENIED;
        assertEquals("Not done", Presenter.result(r));
        r.status = ToolCallRecord.RUNNING;
        assertEquals("", Presenter.result(r));
    }
}
