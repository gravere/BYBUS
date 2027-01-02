package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Creates imported formations in verified default slots and edits names via game controls. */
internal object CruiseTeamTransfer {
    private const val FORMATION="MainUI.FormationUIPanel"
    private const val NAME="MainUI.FormationNameSettingsPopup"
    private const val DECK="MainUI.FormationUIDeckPanel"
    private fun rows(f:CruiseFrame)=(f.raw.optJSONArray("formations")?:JSONArray()).let{a->(0 until a.length()).mapNotNull(a::optJSONObject).filterNot{it.optString("rosterCheck")=="conflict"}}
    fun pending(profiles:List<AutomationProfile>,selected:String?=null)=profiles.filter {
        CruiseTeamBinding.pending(it) && (!it.configuration.has(CruiseLibraryBackup.HINT) || it.id==selected)
    }
    /** Explicit Stop cancels automatic delivery, not the imported draft.
     * An actual task started by the user can still sync it through next(). */
    fun autoSyncAllowed(last:JSONObject?,profiles:List<AutomationProfile>):Boolean {
        val queue=pending(profiles)
        if(queue.isEmpty())return false
        if(last==null||last.optString("status")!="ended"||!last.optBoolean("teamSyncOnly"))return true
        val stopped=last.optJSONObject("teamTransfer")?.optString("profile").orEmpty()
        return queue.none{it.id==stopped}
    }
    // An ordinary launch is not a request to import the entire local library.
    // Only an explicit name edit on its original bound team can run unattended.
    fun launchRename(last:JSONObject?,profiles:List<AutomationProfile>):AutomationProfile? {
        val edits=profiles.filter { p->with(p.configuration) {
            optInt("_gameFormationId",-1) in 0..39 && has("_pendingGameNameParts") &&
                !optBoolean("_gameCreatePending") && !has(CruiseTeamChanges.RESTORE) &&
                !has(CruiseTeamChanges.SAVED) && !has(CruiseLibraryBackup.HINT) &&
                !has("_bybus_name_parts")
        }}
        return pending(edits).firstOrNull { autoSyncAllowed(last,listOf(it)) }
    }
    fun next(s:JSONObject,f:CruiseFrame,now:Long,profiles:List<AutomationProfile>,reserve:(String,Int,String)->Unit,
             bind:(String,JSONObject)->AutomationProfile,selectedProfileId:String?=null,
             release:((String,JSONObject,String)->Boolean)?=null):CruiseBattle.Action? {
        // Scope the work, not the reservations: all other teams still own their slots.
        val list=pending(profiles,selectedProfileId).filter{selectedProfileId==null||it.id==selectedProfileId}
        if(list.isEmpty()){s.remove("teamTransfer");s.remove("transferTeamSnapshot");return null}
        if(f.raw.optJSONObject("battle")?.optBoolean("active")==true)
            return CruisePlanRunner.stop(s,"请先完成当前战斗，再同步编队")
        val old=s.optJSONObject("teamTransfer")
        val profile=list.firstOrNull{it.id==old?.optString("profile")}?:list.first()
        val tx=old?.takeIf{it.optString("profile")==profile.id}?:JSONObject().put("profile",profile.id).put("at",now).also{s.put("teamTransfer",it)}
        // A previous task can return to this slot after a newer edit. Its own
        // snapshot is immutable, but it cannot acknowledge or replace that edit.
        val edited=profile.configuration.has(CruiseTeamChanges.RESTORE) && !s.has(CruiseTeamRestoration.KEY)
        if(edited) {
            val requested=CruiseTeams.gameCode(profile)
            val frozen=s.optJSONObject("teamSnapshot")?.takeIf { s.optString("profileId")==profile.id }
            if(listOfNotNull(frozen,tx.optJSONObject("teamSnapshot")).any {
                    !CruiseTeamBinding.sameCode(requested,CruiseTeams.displayCode(it))
                }) return CruisePlanRunner.stop(s,"本地阵容已更新，已保留新配置。请用新阵容重新启动任务")
        }
        // The observer caches the roster separately from the controls. Never
        // reserve a possibly occupied slot based on a pre-task catalogue.
        if(f.raw.optJSONArray("formations")!=null && f.raw.has("formationsAt") && CruiseTeamSync.freshRows(s,f.raw)==null)
            return wait(s,tx,now,"等待本次编队数据")
        val all=rows(f)
        if(all.isEmpty()) {
            wait(s,tx,now,"等待游戏编队加载")
            return if(s.optString("status")=="paused")null else CruiseTeamSync.navigate(s,f,now)
        }
        var slot=tx.optInt("slot",profile.configuration.optInt("_gameFormationId",profile.configuration.optInt("_gameTargetId",-1)))
        if(profile.configuration.has("_gameTargetBeforeCode")&&!tx.has("beforeCode"))tx.put("beforeCode",profile.configuration.getString("_gameTargetBeforeCode"))
        val localCreation=profile.configuration.optBoolean("_gameCreatePending") &&
            profile.configuration.optBoolean("_gameCreatedHere")
        if(tx.has("findAnother") && !tx.has("slot"))slot= -1
        if(profile.configuration.optBoolean("_gameCreatePending") && f.raw.optBoolean("truncated"))
            return wait(s,tx,now,"等待完整游戏编队")
        if(localCreation) {
            val raw=f.raw.optJSONArray("formations")
            val uncertain=(0 until (raw?.length()?:0)).mapNotNull{raw?.optJSONObject(it)}
                .filter { it.optInt("id",-1) in 0..39 }.groupBy{it.optInt("id")}
                .filterValues { rows -> rows.size!=1 || rows.first().optString("rosterCheck")=="conflict" }
            if(uncertain.isNotEmpty() && (slot<0 || slot in uncertain))
                return wait(s,tx,now,"游戏编队信息有变化，正在重新核对")
        }
        if(slot<0) {
            // Restored slot numbers are hints only. Bind without writing the
            // game only after seeing the full original roster in that slot.
            all.singleOrNull { CruiseLibraryBackup.matches(profile,it.optInt("id",-1),it.optString("code")) }?.let {
                finish(s,bind(profile.id,it))
                return null
            }
            val reserved=profiles.flatMap{p->listOf("_gameFormationId","_gameTargetId").mapNotNull{k->p.configuration.optInt(k,-1).takeIf{n->n>=0}}}.toSet()
            val claim=tx.optJSONObject(CruiseSlotClaims.CONSENT)
            val skipped=tx.optInt("findAnother",-1)
            val source=f.raw.getJSONArray("formations")
            val ids=(0 until source.length()).map{source.optJSONObject(it)?.optInt("id",-1)?:-1}
            if(ids.any{it !in 0..39} || ids.distinct().size!=ids.size || f.raw.optBoolean("truncated"))
                return wait(s,tx,now,"正在重新核对编队栏")
            if(claim!=null && (f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
                    all.size!=source.length()))return wait(s,tx,now,"等待空栏状态稳定")
            val available=JSONArray(all.map {row->
                val verified=CruiseTeamBinding.writableDefault(row) && (!localCreation || CruiseTeamBinding.unused(row))
                if(row.optBoolean("empty")==verified)row else JSONObject(row.toString()).put("empty",verified)
            })
            val chosen=if(claim==null)CruiseTeamBinding.freeSlot(available,reserved+skipped) else {
                if(f.raw.optLong("formationsAt",f.generation)<=claim.getLong("sample"))
                    return wait(s,tx,now,"再次核对游戏空栏")
                val held=all.singleOrNull{it.optInt("id")==claim.getInt("slot")}
                if(held==null || held.optInt("id")==skipped || f.pid!=claim.getInt("pid") ||
                    !CruiseTeamBinding.sameCode(held.optString("code"),claim.getString("code")) ||
                    CruiseSlotClaims.proof(profiles,held)!=claim.getString("proof")) {
                    tx.remove(CruiseSlotClaims.CONSENT)
                    return wait(s,tx,now,"编队有变化，正在重新核对")
                }
                held
            }
            val occupied=all.filterNot{CruiseTeamBinding.writableDefault(it) ||
                (localCreation && CruiseTeamBinding.unused(it))}
            val exact=CruiseTeamDuplicates.matches(profile,occupied)
            val useDeployment=(localCreation || chosen==null) && exact.isEmpty()
            val matches=if(useDeployment) {
                val team=CruiseTeams.resolve(profile)
                val compatible=CruiseTeamDuplicates.deploymentMatches(team,occupied)
                // Some rows encode starter equipment as zero. As with a pasted roster,
                // require independent equipped IDs and let the user choose to reuse.
                val requested=JSONObject().put("team_code",CruiseTeams.displayCode(team))
                if(compatible.isNotEmpty())compatible else occupied.filter { row->
                    CruiseTeamBinding.importedReceipt(requested.put("_gameFormationId",row.getInt("id")),row)
                }
            } else exact
            runCatching{
                CruiseDecisionTrail.roster(s,f.raw,SmartPlanner.rows(available),reserved,chosen?.optInt("id"),matches,now)
            }
            if(tx.optString("duplicateChoice")=="reuse") {
                val reused=matches.singleOrNull{it.optInt("id",-1)==tx.optInt("reuseSlot",-2)&&
                    CruiseTeamBinding.sameCode(it.optString("code"),tx.optString("reuseCode"))}
                if(reused==null) {
                    tx.remove("duplicateChoice");s.remove("duplicatePromptShown")
                    return CruisePlanRunner.stop(s,"原编队已变化，请重新核对后继续")
                }
                // Consent to reuse the formation never grants a rename of someone else's slot.
                val bound=bind(profile.id,JSONObject(reused.toString()).put("_keepImportedName",true).put("_reused",true))
                CruiseTeamSession.bound(s,bound)
                listOf("teamTransfer","transferTeamSnapshot","teamDuplicate","planNavigation").forEach(s::remove)
                s.put("label","已沿用游戏内编队，未新增编队栏");return null
            }
            if(matches.isNotEmpty()&&tx.optString("duplicateChoice")!="new") {
                CruiseTeamDuplicates.request(s,profile,matches,chosen==null,useDeployment);return null
            }
            if(localCreation && chosen!=null && tx.optString("duplicateChoice")!="new" &&
                !tx.optBoolean("confirmedNameCollision")) {
                val clashes=CruiseTeamDuplicates.nameClashes(profile,occupied)
                if(clashes.isNotEmpty()) {
                    CruiseTeamDuplicates.request(s,profile,clashes,conflict=CruiseTeamDuplicates.NAME)
                    return null
                }
            }
            if(chosen==null) {
                val held=all.filter { it.optInt("id",-1) in reserved && it.optInt("id")!=skipped &&
                    CruiseTeamBinding.writableDefault(it) }
                if(held.isNotEmpty() && all.size==source.length()) {
                    for(blank in held.sortedBy{it.getInt("id")}) {
                        val proof=CruiseSlotClaims.proof(profiles,blank)?:continue
                        val id=blank.getInt("id")
                        val owners=CruiseSlotClaims.owners(profiles,id)
                        val title=owners.first().displayName.let{if(owners.size==1)"「$it」" else "「$it」等 ${owners.size} 支队伍"}
                        CruiseTeamDuplicates.request(s,profile,emptyList(),conflict=CruiseTeamDuplicates.RELEASE)
                        s.getJSONObject("teamDuplicate")
                            .put("detail","游戏第 ${id+1} 栏为空。使用后，$title 会保留在 BYBUS，只解除与这个空栏的关联。")
                            .put(CruiseSlotClaims.CONSENT,JSONObject().put("slot",id).put("proof",proof)
                                .put("code",blank.getString("code")).put("pid",f.pid)
                                .put("sample",f.raw.optLong("formationsAt",f.generation)))
                        return null
                    }
                }
                // A read-only empty roster with an unknown label or incomplete
                // equipment is not a full library, for local or imported drafts.
                val incomplete=all.any { CruiseTeamBinding.unused(it) && !CruiseTeamBinding.writableDefault(it) }
                if(incomplete || all.size!=source.length()){
                    if(!tx.has("rereadSince"))tx.put("rereadSince",now)
                    if(CruiseWaitClock.elapsed(s,tx.getLong("rereadSince"),now)<5500){
                        wait(s,tx,now,"正在核对空编队栏")
                        return if(s.optString("status")=="paused")null else CruiseTeamSync.navigate(s,f,now)
                    }
                    return CruisePlanRunner.stop(s,"暂未核实空栏名称或阵容，请在编队页重试，未覆盖现有队伍")
                }
                if(held.isNotEmpty())return CruisePlanRunner.stop(s,"空栏还有未确认的本机编辑，请先核对对应队伍")
                if(localCreation || tx.optString("duplicateChoice")!="new") {
                    CruiseTeamDuplicates.request(s,profile,emptyList(),full=true,conflict=CruiseTeamDuplicates.FULL)
                    return null
                }
                // The player may deliberately have declined an exact match. Never reuse
                // that team implicitly or tell them no matching team exists.
                return CruisePlanRunner.stop(s,"已选择新建，暂时没有空编队栏。原编队已保留")
            }
            val live=all.single{it.optInt("id")==chosen.getInt("id")}
            if(!live.optBoolean("empty") && CruiseTeamBinding.stockWithoutTemplate(live)){
                val sampled=f.raw.optLong("formationsAt")
                val proof=tx.optJSONObject("candidate")
                val slotId=live.getInt("id")
                // Native capture emits a list only after encoding every slot. Some
                // accounts expose fewer than 40. Require a dense, stable catalogue.
                if(sampled<=0 || f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
                    ids.size!=all.size || ids.sorted()!=ids.indices.toList() || all.count{it.opt("current")==true}!=1) {
                    tx.remove("candidate")
                    return wait(s,tx,now,"等待完整编队和当前栏位")
                }
                if(proof==null || proof.optInt("slot",-1)!=slotId || proof.optInt("pid")!=f.pid || proof.optInt("count")!=ids.size ||
                    !CruiseTeamBinding.sameCode(proof.optString("code"),live.getString("code"))) {
                    tx.put("candidate",JSONObject().put("slot",slotId).put("pid",f.pid)
                        .put("count",ids.size).put("sample",sampled).put("code",live.getString("code")))
                    return wait(s,tx,now,"正在复核第 "+(slotId+1)+" 个空栏")
                }
                if(sampled<=proof.optLong("sample"))return wait(s,tx,now,"等待游戏重新读取空栏")
                tx.put("stockFallback",true)
            }
            if(claim!=null) {
                if(release?.invoke(profile.id,live,claim.getString("proof"))!=true) {
                    tx.remove(CruiseSlotClaims.CONSENT)
                    return wait(s,tx,now,"本机队伍已变化，正在重新核对")
                }
                tx.remove(CruiseSlotClaims.CONSENT)
            } else reserve(profile.id,live.getInt("id"),live.getString("code"))
            tx.remove("candidate")
            tx.remove("findAnother")
            slot=chosen.getInt("id");tx.put("slot",slot).put("beforeCode",chosen.getString("code")).put("beforeName",chosen.optJSONArray("nameParts")?:JSONArray())
        }
        val row=all.singleOrNull{it.optInt("id",-1)==slot}?:return wait(s,tx,now,"等待目标编队")
        tx.put("slot",slot)
        val inventory=f.raw.optJSONObject("inventory")
        val restoring=profile.configuration.has(CruiseTeamChanges.RESTORE)
        val creating=profile.configuration.optBoolean("_gameCreatePending")
        val staged=tx.optJSONObject("teamSnapshot")
        // Never change the code in the middle of pasting, or while waiting for its receipt.
        val inFlight=s.has("appliedTeamCode") || s.has("teamCodeInput") || s.has("verifiedGameSlot")
        val checkStock=creating && !restoring && tx.has("beforeCode") && !inFlight
        if(checkStock && tx.has("fallbackSession") &&
            tx.optString("fallbackProfileCode")!=CruiseTeams.displayCode(CruiseTeams.resolve(profile)))
            return CruisePlanRunner.stop(s,"本地阵容已修改，请重新导入")
        if((staged==null || checkStock) && (inventory!=null || tx.has("fallbackSession")) &&
            (inventory==null || !inventory.optBoolean("ready") || !inventory.optBoolean("complete")))
            return wait(s,tx,now,"等待已拥有人格与 E.G.O")
        if(checkStock && inventory!=null &&
            (CruiseInventory.ownedItems(inventory,"identities").isNullOrEmpty() ||
             CruiseInventory.ownedItems(inventory,"egos").isNullOrEmpty()))
            return wait(s,tx,now,"等待完整的人格与 E.G.O 库存")
        val session=inventory?.optString("session").orEmpty()
        if(creating && tx.has("fallbackApproved") && inFlight && session!=tx.optString("fallbackSession"))
            return CruisePlanRunner.stop(s,"游戏账号或进程已变化，请重新核对替代阵容")
        val refresh=checkStock && inventory!=null &&
            (staged?.has("_requestedCode")!=true || tx.has("fallbackSession"))
        val wanted=staged?.takeUnless{refresh} ?: runCatching {
            val frozen=s.optJSONObject("teamSnapshot")?.takeIf{s.optString("profileId")==profile.id}
            CruiseInventory.execution(staged?:frozen?:CruiseTeams.resolve(profile),inventory,f.raw.optJSONArray("formations"))
                .put("_gameFormationId",slot)
        }.getOrElse{return CruisePlanRunner.stop(s,it.message?:"等待初始人格读取")}
        if(checkStock && inventory!=null && !wanted.has("_requestedCode") &&
            CruiseInventory.missing(wanted,inventory).isNotEmpty())
            return wait(s,tx,now,"缺少指定人格，等待核对初始阵容")
        // Preserve the user's template and the frozen normal task.
        tx.put("teamSnapshot",wanted)
        val changes=if(checkStock)CruiseTeamSubstitution.changes(wanted) else null
        if(changes!=null && session.isBlank())return wait(s,tx,now,"等待读取本次游戏的持有情况")
        if(checkStock) {
            tx.put("missingIdentities",changes?.sinners?.size?:0).put("missingEgos",changes?.egos?:0)
            if(changes==null) {
                tx.remove("fallbackSession")
                tx.remove("fallbackApproved")
                tx.remove("fallbackProfileCode")
            }
        }
        if(changes!=null && (tx.optString("fallbackApproved")!=wanted.optString("team_code") ||
                tx.optString("fallbackSession")!=session)) {
            s.remove("transferTeamSnapshot")
            s.remove("teamTransferCheck")
            CruiseTeamSubstitution.ask(s,tx,profile,wanted,session,changes)
            return null
        }
        s.put("transferTeamSnapshot",wanted)
        if(edited && !CruiseTeamBinding.sameCode(CruiseTeams.gameCode(profile),wanted.optString("team_code")))
            return CruisePlanRunner.stop(s,"当前账号无法按保存的阵容同步，请核对人格和 E.G.O。已保留本地配置")
        val same=(!creating&&!restoring)||CruiseTeamBinding.sameCode(wanted.optString("team_code"),row.optString("code")) ||
            (creating && !restoring && tx.has("beforeCode") && CruiseTeamBinding.importedReceipt(wanted,row))
        if(restoring&&!same&&!CruiseTeamBinding.sameCode(profile.configuration.getString(CruiseTeamChanges.RESTORE),row.optString("code")))
            return CruisePlanRunner.stop(s,"游戏编队再次变化，未覆盖；请返回 BYBUS 重新确认")
        tx.put("rosterMatched",same)
        // A matching roster does not grant permission to rename a slot which changed before confirmation.
        val desired=profile.configuration.optJSONArray("_pendingGameNameParts")
        if(localCreation && same && desired!=null && !tx.optBoolean("nameConfirmed")) {
            val parts=row.optJSONArray("nameParts")?:return wait(s,tx,now,"等待目标编队名称加载")
            if(parts.length()>0 && FormationNameCatalog.parts(parts)!=FormationNameCatalog.parts(desired)) {
                CruiseTeamDuplicates.request(s,profile,listOf(row),conflict=CruiseTeamDuplicates.TAKEN)
                return null
            }
        }
        if(profile.configuration.optBoolean("_gameCreatePending")&&!same&&tx.has("beforeCode")) {
            val parts=row.optJSONArray("nameParts")
            val unchanged=CruiseTeamBinding.sameCode(tx.getString("beforeCode"),row.optString("code"))
            if(tx.optBoolean("stockFallback") && unchanged && parts?.length()==0 &&
                !CruiseTeamBinding.stockWithoutTemplate(row,allowSelected=true))
                return wait(s,tx,now,"等待原空栏阵容重新确认")
            s.put("teamTransferCheck",JSONObject().put("slot",slot).put("namesReadable",parts!=null)
                .put("originalCodeMatches",unchanged).put("requestedCodeMatches",same)
                .put("nameParts",parts?.length()?:-1))
            if(!unchanged || parts!=null && FormationNameCatalog.parts(parts)!=FormationNameCatalog.parts(tx.optJSONArray("beforeName")?:JSONArray())) {
                // A confirm event and the full equipment list arrive on different frames.
                // Do not resend the code or bind a transient partial roster.
                if(CruiseTeamSubstitution.awaitingReceipt(s,tx,f,row,wanted,now)) {
                    s.put("label","正在核对导入后的人格和 E.G.O")
                    return null
                }
                if(CruiseTeamChanges.known(row.optString("code"))==null)
                    return wait(s,tx,now,"等待目标编队完整读取")
                CruiseTeamDuplicates.request(s,profile,listOf(row),conflict=CruiseTeamDuplicates.TAKEN)
                val different=if(unchanged) "名称" else CruiseTeamChanges.differences(wanted,row.getString("code")).joinToString("、")
                val after=tx.has("afterConfirm")
                val message=if(after)"游戏返回的编队与导入目标不一致" else "预留的编队栏已变化"
                s.getJSONObject("teamDuplicate").put("detail",message+"（"+different+"）。已保留当前阵容，可以改用其他空位。")
                return null
            }
            // Missing metadata is not evidence that the user renamed this slot.
            if(parts==null) {
                wait(s,tx,now,"等待目标编队名称加载")
                return if(s.optString("status")=="paused")null else CruiseTeamSync.navigate(s,f,now)
            }
        }
        val codePopup=CruisePlanRunner.data(f,"LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup").isNotEmpty()
        val windows=CruisePlanRunner.data(f,NAME)
        if(windows.size>1)return wait(s,tx,now,"等待名称窗口稳定")
        val namePopup=windows.singleOrNull()
        tx.put("editorVisible",namePopup!=null)
        if(same&&!codePopup&&namePopup==null&&(desired==null||
                row.optJSONArray("nameParts")!=null&&FormationNameCatalog.parts(desired)==FormationNameCatalog.parts(row.optJSONArray("nameParts")))) {
            finish(s,bind(profile.id,row))
            return null
        }
        val panel=CruisePlanRunner.data(f,FORMATION).singleOrNull()
        if(panel==null || panel.optBoolean("battle",true)) {
            return CruiseTeamSync.navigate(s,f,now)
        }
        if(CruiseTeamSelection.selected(f)!=slot) {
            if(namePopup!=null)return CruisePlanRunner.stop(s,"名称窗口不属于目标编队，请关闭后继续")
            val control=CruiseTeamSelection.control(f,slot)
            if(control!=null){tx.remove("unlocatedSince");return CruisePlanRunner.send(s,f,control,"选择游戏编队 ${slot+1}",now,"plan_team_select")}
            if(!tx.has("unlocatedSince"))tx.put("unlocatedSince",now)
            // Model discovery precedes the entrance animation's clickable geometry.
            // Re-read it before deciding that scrolling or user intervention is needed.
            if(now-tx.optLong("unlocatedSince")<1500){s.put("label","等待编队列表展开");return null}
            return CruiseTeamSelection.reveal(s,f,slot,now)
        }
        if(!same) {
            if(namePopup!=null)return CruisePlanRunner.stop(s,"请关闭名称窗口后继续导入")
            // Keep the original itinerary frozen, but retain all wait/receipt state
            // on the transaction that actually dispatched the input.
            val action=CruiseTeamApply.next(s,f,panel,now,transfer=wanted)
            tx.put("at",now)
            return action
        }
        if(CruisePlanRunner.data(f,"LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup").isNotEmpty())
            return wait(s,tx,now,"等待编队导入完成")
        if(desired!=null) {
            // The background formatter can emit valid names but no filter catalogue.
            // The selected deck's actual dialog owns its current terms and limit.
            val want=runCatching {FormationNameCatalog.parts(CruiseConfigExport.nameParts(desired))}
                .getOrElse{return CruisePlanRunner.stop(s,"名称词条无效，请重新选择")}
            val portable=profile.configuration.optBoolean("_gameCreatePending") &&
                profile.configuration.optJSONArray("_bybus_name_parts")?.let{FormationNameCatalog.parts(it)}==want
            tx.put("portableLabel",portable)
            fun localLabel():CruiseBattle.Action? {
                if(!portable || (namePopup!=null && tx.optBoolean("nameConfirmed")))
                    return CruisePlanRunner.stop(s,"编队已核对，游戏名称词条无法匹配，请重新选择名称")
                if(namePopup!=null) {
                    if(tx.has("cancelName"))return wait(s,tx,now,"等待名称窗口关闭")
                    val cancel=CruisePlanRunner.button(f,namePopup,"close")?:return wait(s,tx,now,"等待名称取消按钮")
                    return CruisePlanRunner.send(s,f,cancel,"保留游戏原名，使用导入备注",now)?.also{
                        tx.put("cancelName",true).put("at",now)
                    }
                }
                finish(s,bind(profile.id,JSONObject(row.toString()).put("_keepImportedName",true)))
                s.put("keptImportedName",true).put("label","编队已导入，名称保留在 BYBUS 备注中")
                return null
            }
            if(tx.has("cancelName"))return localLabel()
            // Missing name tokens do not invalidate a verified full roster.
            // An imported label can be kept locally, but an explicit rename
            // still needs the selected game's own name editor and readback.
            if(namePopup==null && row.optJSONArray("nameParts")==null && portable && same){
                if(!tx.has("nameUnavailableAt")){
                    tx.put("nameUnavailableAt",now).put("nameSample",f.raw.optLong("formationsAt",f.generation))
                }
                val fresh=f.raw.optLong("formationsAt",f.generation)>tx.optLong("nameSample")
                if(fresh && !f.raw.optBoolean("truncated") &&
                    CruiseWaitClock.elapsed(s,tx.optLong("nameUnavailableAt"),now)>=2500)return localLabel()
                return wait(s,tx,now,"编队已匹配，核对名称")
            }
            tx.remove("nameUnavailableAt");tx.remove("nameSample")
            if(namePopup!=null) {
                val owned=tx.optInt("editPid",-1)==f.pid &&
                    tx.optInt("editSlot",-1)==slot
                if(!owned && !tx.has("nameConfirmed"))
                    return CruisePlanRunner.stop(s,"请先关闭已打开的改名窗口，再继续同步")
                val editor=namePopup.optInt("instance")
                if(tx.has("editorInstance") && tx.optInt("editorInstance")!=editor)
                    return CruisePlanRunner.stop(s,"改名窗口已变化，未提交名称")
                tx.put("editorInstance",editor)
                val current=namePopup.optJSONArray("nameParts")?.let{a->
                    runCatching{FormationNameCatalog.parts(CruiseConfigExport.nameParts(a))}.getOrNull()
                }
                // Some clients lose NameData once a toggle changes. Only the exact
                // transition we issued can recover a single ordered selection.
                val have=current ?: if(!f.raw.optBoolean("truncated") &&
                    FormationNameCatalog.singleSelection(namePopup,want,tx.optInt("singleTermControl")))want
                else {
                    if(!tx.has("missingPartsAt"))tx.put("missingPartsAt",now).put("missingPartsFrame",f.elapsed)
                    if(owned && portable && !tx.optBoolean("nameConfirmed") && !f.raw.optBoolean("truncated") &&
                        f.elapsed>tx.optLong("missingPartsFrame") &&
                        CruiseWaitClock.elapsed(s,tx.optLong("missingPartsAt"),now)>=2500)return localLabel()
                    return wait(s,tx,now,"正在核对名称词条")
                }
                tx.remove("missingPartsAt");tx.remove("missingPartsFrame")
                if(have==want) {
                    if(tx.optBoolean("nameConfirmed"))return wait(s,tx,now,"等待名称保存")
                    val confirm=CruisePlanRunner.button(f,namePopup,"confirm")?:return wait(s,tx,now,"等待名称确认")
                    s.remove("planNavigation")
                    return CruisePlanRunner.send(s,f,confirm,"保存游戏队伍名称",now)?.also{
                        tx.put("nameConfirmed",true).put("at",now)
                    }
                }
                if(tx.optBoolean("nameConfirmed"))return CruisePlanRunner.stop(s,"游戏返回的名称不同，未重复提交")
                val options=FormationNameCatalog.liveChoices(namePopup,want)
                if(options==null) {
                    if(!tx.has("termsSince"))tx.put("termsSince",now)
                    if(CruiseWaitClock.elapsed(s,tx.getLong("termsSince"),now)<4000 || f.raw.optBoolean("truncated"))
                        return wait(s,tx,now,"核对当前编队名称选项")
                    return localLabel()
                }
                tx.remove("termsSince")
                val prefix=have.zip(want).takeWhile{it.first==it.second}.size
                if(prefix!=have.size)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,namePopup,"clear"),"重新选择名称词条",now)
                val part=want.getOrNull(have.size)?:return CruisePlanRunner.stop(s,"名称状态已变化")
                val option=options.getValue(part)
                val control=CruisePlanRunner.button(f,option,"select")
                if(control==null)return scroll(s,f,tx,now,"formation_name_scroll","plan_scroll_name","${part.key}:${part.value}")
                tx.put("at",now);s.remove("planNavigation")
                return CruisePlanRunner.send(s,f,control,"选择名称词条 ${have.size+1}/${want.size}",now)?.also{
                    if(have.isEmpty() && want.size==1 && option.opt("selected")==false)
                        tx.put("singleTermControl",control.id)
                }
            }
            if(row.optJSONArray("nameParts")==null || FormationNameCatalog.parts(row.optJSONArray("nameParts"))!=want) {
                if(tx.optBoolean("nameConfirmed")){
                    // The roster has been read back in the selected slot and the
                    // name dialog has closed. Some clients retain the old name.
                    // Keep an imported label locally without sending a second edit.
                    if(portable && !f.raw.optBoolean("truncated") &&
                        CruiseWaitClock.elapsed(s,tx.optLong("at",now),now)>=5000)return localLabel()
                    return wait(s,tx,now,"等待游戏确认名称")
                }
                val deck=CruisePlanRunner.data(f,DECK).singleOrNull()
                val rename=deck?.let{CruisePlanRunner.button(f,it,"rename")}
                if(rename==null) {
                    if(!tx.has("renameSince"))tx.put("renameSince",now)
                    if(portable && !f.raw.optBoolean("truncated") && CruiseWaitClock.elapsed(s,tx.getLong("renameSince"),now)>=5000)
                        return localLabel()
                    return wait(s,tx,now,"等待目标队伍的名称按钮")
                }
                tx.remove("renameSince")
                return CruisePlanRunner.send(s,f,rename,"编辑游戏队伍名称",now)?.also {
                tx.put("editPid",f.pid).put("editSlot",slot).put("at",now)
                listOf("editorInstance","singleTermControl","missingPartsAt","missingPartsFrame").forEach(tx::remove)
            }
            }
        } else if(namePopup!=null)return CruisePlanRunner.stop(s,"请关闭名称窗口后继续")
        finish(s,bind(profile.id,row))
        return null
    }
    private fun finish(s:JSONObject,bound:AutomationProfile) {
        CruiseTeamSession.bound(s,bound)
        listOf("teamTransfer","transferTeamSnapshot","teamApplyWait","teamCodeInput","appliedTeamCode","verifiedGameSlot","planNavigation").forEach(s::remove)
        s.put("label","编队已同步到游戏")
    }
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,label:String):CruiseBattle.Action? {
        if(CruiseWaitClock.expired(s,tx.optLong("at",now),now))return CruisePlanRunner.stop(s,"$label，进度已保留")
        s.put("label",label);return null
    }
    private fun scroll(s:JSONObject,f:CruiseFrame,tx:JSONObject,now:Long,role:String,purpose:String,target:String):CruiseBattle.Action? {
        val control=f.controls.singleOrNull{it.role==role}?:run {
            if(!tx.has("scrollWaitAt"))tx.put("scrollWaitAt",now)
            s.put("label","等待编队列表就绪")
            return if(CruiseWaitClock.elapsed(s,tx.optLong("scrollWaitAt"),now)>15_000)CruisePlanRunner.stop(s,"未读到编队滚动区域，进度已保留") else null
        }
        tx.remove("scrollWaitAt")
        val key="$role:$target"
        if(tx.optString("scrollTarget")!=key){tx.put("scrollTarget",key).put("scrollCount",0)}
        val n=tx.optInt("scrollCount")
        if(n>=24)return CruisePlanRunner.stop(s,"未找到目标编队选项，未修改其他队伍")
        tx.put("scrollCount",n+1).put("at",now);s.remove("planNavigation")
        s.put("label","查找编队选项")
        return CruiseBattle.Action(control,purpose,dragY=if(n<12)-.25 else .25)
    }
}
