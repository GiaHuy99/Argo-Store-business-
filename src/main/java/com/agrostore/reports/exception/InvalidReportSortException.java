package com.agrostore.reports.exception;

import java.util.Collection;
import java.util.TreeSet;

/**
 * An unrecognised {@code sort} field on a FIN-08 dimension report. Silently serving the default
 * ordering hides a client-side typo behind a 200, so the field is named back to the caller
 * together with the fields that are accepted.
 *
 * <p>The accepted set <em>is</em> the whitelist the comparators are keyed by, so echoing it leaks
 * nothing: no caller-supplied string ever reaches a query, which is why there is no injection
 * surface on this parameter.
 */
public class InvalidReportSortException extends ReportsBusinessException {

    public InvalidReportSortException(String field, Collection<String> allowed) {
        super(400, "INVALID_SORT_FIELD",
                "Không sắp xếp được theo: " + field + ". Chấp nhận: " + new TreeSet<>(allowed),
                "Không sắp xếp được theo trường '" + field + "'");
    }
}
